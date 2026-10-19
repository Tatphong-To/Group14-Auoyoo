package com.itproject.backend.testsupport;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.SQLFeatureNotSupportedException;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Logger;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 2D เท่านั้น — ลำดับและการทำงานของ L1/L2 กับ Spring Boot จริง (context เล็กที่มีแค่ DataSourceAutoConfiguration)
 * เคสปฏิเสธ (ORD-1/2/5/7) ต้องล้มก่อนมี TCP; เคสที่ต้องมี test DB (ORD-4/8/14/15) ต้องเปิด scripts/test-db.ps1 -Mode seeded ก่อน
 * Surefire ไม่รันไฟล์ *IT โดยอัตโนมัติ: รันด้วย mvnw test -Dtest=GuardLifecycleIT
 */
class GuardLifecycleIT {

    private static final String DECOY_USER = "auoyoo_decoy_user";
    private static final String DECOY_PASSWORD = "auoyoo_decoy_only_pw";

    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class DataSourceOnly {
    }

    /** ORD-2: JdbcConnectionDetails เปลี่ยน URL หลัง L1 (before-init) — L2 ต้องเห็นค่าสุดท้ายและปฏิเสธ */
    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class OverriddenConnectionDetails {

        @Bean
        JdbcConnectionDetails jdbcConnectionDetails() {
            return new JdbcConnectionDetails() {
                @Override
                public String getUsername() {
                    return TestDatabaseGuard.USERNAME;
                }

                @Override
                public String getPassword() {
                    return "x";
                }

                @Override
                public String getJdbcUrl() {
                    return "jdbc:postgresql://127.0.0.1:5432/auoyoo_test";
                }
            };
        }
    }

    /**
     * ORD-3-neg: test config ที่เริ่ม pool ก่อนถึง L2 (before-init) — ตอนนั้นยังไม่มี token ของ L0
     * connection แรกต้องถูก L0 ปฏิเสธก่อน TCP (DENY_NO_TOKEN) bean จึงล้มก่อน L2 จะ seal ได้
     */
    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class PoolStartedBeforeL2 {

        @Bean
        static BeanPostProcessor startPoolBeforeL2() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessBeforeInitialization(Object bean, String beanName) {
                    if (bean instanceof HikariDataSource hikari) {
                        try (Connection ignored = hikari.getConnection()) {
                            // ไม่ควรได้ connection — pool ยังไม่มี token
                        } catch (SQLException | RuntimeException e) {
                            throw new IllegalStateException("ORD-3 pool started before L2 was refused", e);
                        }
                    }
                    return bean;
                }
            };
        }
    }

    // ===== ORD-3-pos: สังเกตสถานะ pool ก่อน L2 (before-init) — อ่านค่าอย่างเดียว ไม่เรียก getConnection() =====

    /** สถานะของ HikariDataSource ที่ before-init observer เห็น และ seq ของ L0 ตอนนั้น */
    record PoolObservation(boolean poolMxBeanNull, boolean running, long l0Seq) {
    }

    static final AtomicReference<PoolObservation> ORD3POS_OBSERVED = new AtomicReference<>();

    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class PoolObservedBeforeL2 {

        @Bean
        static BeanPostProcessor observePoolBeforeL2() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessBeforeInitialization(Object bean, String beanName) {
                    if (bean instanceof HikariDataSource hikari) {
                        ORD3POS_OBSERVED.set(new PoolObservation(hikari.getHikariPoolMXBean() == null, hikari.isRunning(),
                                L0Registry.currentSeq()));
                    }
                    return bean;
                }
            };
        }
    }

    // ===== ORD-9 / ORD-12: เปลี่ยน DataSource หลัง L2 (after-init BPP ของเทสต์ทำงานหลัง L2) =====
    // pool ตัวจริงที่ L2 seal ไว้ไม่ได้ถูก Spring ปิดเมื่อ bean ถูกห่อ/แทนที่ -> เก็บ reference ไว้ปิดเองใน finally

    static final AtomicReference<HikariDataSource> ORD9A_RAW = new AtomicReference<>();
    static final AtomicReference<HikariDataSource> ORD9B_RAW = new AtomicReference<>();
    static final AtomicReference<HikariDataSource> ORD9B_REPLACEMENT = new AtomicReference<>();
    static final AtomicReference<HikariDataSource> ORD12_RAW = new AtomicReference<>();

    /** ORD-9a: ส่งงานต่อให้ pool จริง แต่ unwrap / isWrapperFor ไม่ได้ */
    static final class OpaqueDataSource implements DataSource {

        private final DataSource target;

        OpaqueDataSource(DataSource target) {
            this.target = target;
        }

        @Override
        public Connection getConnection() throws SQLException {
            return target.getConnection();
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return target.getConnection(username, password);
        }

        @Override
        public PrintWriter getLogWriter() throws SQLException {
            return target.getLogWriter();
        }

        @Override
        public void setLogWriter(PrintWriter out) throws SQLException {
            target.setLogWriter(out);
        }

        @Override
        public void setLoginTimeout(int seconds) throws SQLException {
            target.setLoginTimeout(seconds);
        }

        @Override
        public int getLoginTimeout() throws SQLException {
            return target.getLoginTimeout();
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            return target.getParentLogger();
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            throw new SQLException("OpaqueDataSource cannot be unwrapped");
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) {
            return false;
        }
    }

    /** ORD-9b: Hikari ตัวใหม่ (URL/user ที่อนุญาต แต่ไม่ได้ผ่าน L2 จึงไม่มี token) */
    static HikariDataSource unsealedReplacementLike(HikariDataSource raw) {
        HikariDataSource replacement = new HikariDataSource();
        replacement.setPoolName("ord9b-replacement-" + UUID.randomUUID());
        replacement.setJdbcUrl(TestDatabaseGuard.JDBC_URL);
        replacement.setUsername(raw.getUsername());
        replacement.setPassword(raw.getPassword());
        replacement.setMaximumPoolSize(1);
        replacement.setInitializationFailTimeout(1);
        replacement.setConnectionTimeout(2000);
        return replacement;
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class OpaqueWrapper {

        @Bean
        static BeanPostProcessor wrapInOpaqueProxy() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof HikariDataSource hikari) {
                        ORD9A_RAW.set(hikari);
                        return new OpaqueDataSource(hikari);
                    }
                    return bean;
                }
            };
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class ReplacedDataSource {

        @Bean
        static BeanPostProcessor replaceWithUnsealedPool() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof HikariDataSource hikari && hikari != ORD9B_REPLACEMENT.get()) {
                        ORD9B_RAW.set(hikari);
                        HikariDataSource replacement = unsealedReplacementLike(hikari);
                        ORD9B_REPLACEMENT.set(replacement);
                        return replacement;
                    }
                    return bean;
                }
            };
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class DelegatingWrapper {

        @Bean
        static BeanPostProcessor wrapInDelegatingDataSource() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof HikariDataSource hikari) {
                        ORD12_RAW.set(hikari);
                        return new DelegatingDataSource(hikari);
                    }
                    return bean;
                }
            };
        }
    }

    private static void closeQuietly(AtomicReference<HikariDataSource> ref) {
        HikariDataSource ds = ref.getAndSet(null);
        if (ds != null) {
            ds.close();
        }
    }

    /** ALLOWED / TCP จริงทั้งหมดต้องเป็นของ pool ที่ L2 seal (ชื่อ auoyoo-test-*) และไปที่ 127.0.0.1:55432 เท่านั้น */
    private static List<L0Registry.Attempt> assertTcpOnlyFromSealedPools(long before) {
        List<L0Registry.Attempt> tcp = tcpAttemptsSince(before);
        assertThat(tcp).allSatisfy(a -> {
            assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
            assertThat(a.poolName()).startsWith("auoyoo-test-");
            assertThat(a.endpoint()).isEqualTo("127.0.0.1:" + TestDatabaseGuard.PORT);
        });
        return tcp;
    }

    /** URL ที่ไม่อนุญาตสำหรับ ORD-6: port 1 (ไม่ใช่ 5432/5433 และไม่มีอะไรฟัง) — L1 ต้องปฏิเสธก่อนสร้าง context */
    private static final String DISALLOWED_URL = "jdbc:postgresql://127.0.0.1:1/auoyoo_test";

    static ConfigurableApplicationContext start(Class<?> source, String... args) {
        return new SpringApplicationBuilder(source)
                .web(WebApplicationType.NONE)
                .initializers(TestDatabaseGuardContextCustomizerFactory.initializer())
                .run(args);
    }

    private static List<L0Registry.Attempt> tcpAttemptsSince(long seq) {
        return L0Registry.attemptsSince(seq).stream().filter(L0Registry.Attempt::superConnectCalled).toList();
    }

    /** ORD-1: URL ไป 5432 (args มี precedence สูงกว่า test config) -> L1 ปฏิเสธก่อนสร้าง context */
    @Test
    @Timeout(60)
    void ord1_l1RejectsPort5432BeforeAnyContextOrConnection() {
        long before = L0Registry.currentSeq();
        assertThatThrownBy(() -> start(DataSourceOnly.class, "--spring.datasource.url=jdbc:postgresql://127.0.0.1:5432/auoyoo_test").close())
                .hasStackTraceContaining("AUOYOO_GUARD_L1");
        assertThat(L0Registry.attemptsSince(before)).isEmpty();
    }

    /** ORD-6a: OS env (SPRING_DATASOURCE_URL ผ่าน SystemEnvironmentPropertySource) ชนะ test config -> L1 ต้องเห็นและปฏิเสธ */
    @Test
    @Timeout(60)
    void ord6a_l1RejectsUrlFromSystemEnvironment() {
        long before = L0Registry.currentSeq();
        Map<String, Object> osEnv = new HashMap<>(System.getenv());
        osEnv.put("SPRING_DATASOURCE_URL", DISALLOWED_URL);
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().replace(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
                new SystemEnvironmentPropertySource(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, osEnv));

        assertThatThrownBy(() -> new SpringApplicationBuilder(DataSourceOnly.class)
                .environment(environment)
                .web(WebApplicationType.NONE)
                .initializers(TestDatabaseGuardContextCustomizerFactory.initializer())
                .run().close())
                .satisfies(e -> assertGuardMessage(e, "AUOYOO_GUARD_L1", "port ไม่ใช่ " + TestDatabaseGuard.PORT));
        assertThat(L0Registry.attemptsSince(before)).isEmpty();
    }

    /** ORD-6b: JVM system property (-Dspring.datasource.url) ชนะ test config -> L1 ต้องเห็นและปฏิเสธ; คืนค่าเดิมเสมอ */
    @Test
    @Timeout(60)
    void ord6b_l1RejectsUrlFromJvmSystemProperty() {
        long before = L0Registry.currentSeq();
        String previous = System.getProperty("spring.datasource.url");
        try {
            System.setProperty("spring.datasource.url", DISALLOWED_URL);
            assertThatThrownBy(() -> start(DataSourceOnly.class).close())
                    .satisfies(e -> assertGuardMessage(e, "AUOYOO_GUARD_L1", "port ไม่ใช่ " + TestDatabaseGuard.PORT));
        } finally {
            if (previous == null) {
                System.clearProperty("spring.datasource.url");
            } else {
                System.setProperty("spring.datasource.url", previous);
            }
        }
        assertThat(System.getProperty("spring.datasource.url")).isEqualTo(previous);
        assertThat(L0Registry.attemptsSince(before)).isEmpty();
    }

    /** ORD-3-neg: pool ที่เริ่มก่อน L2 ไม่มี token -> L0 ปฏิเสธก่อน TCP และ L2 ไม่ได้ seal อะไร */
    @Test
    @Timeout(60)
    void ord3neg_poolStartedBeforeL2IsRefusedByL0() {
        long before = L0Registry.currentSeq();
        assertThatThrownBy(() -> start(PoolStartedBeforeL2.class, "--spring.datasource.hikari.connection-timeout=2000").close())
                .satisfies(e -> {
                    assertGuardMessage(e, "AUOYOO_GUARD_L0 DENY_NO_TOKEN");
                    assertThat(describeChain(e)).doesNotContain("AUOYOO_GUARD_L2");
                });
        List<L0Registry.Attempt> attempts = L0Registry.attemptsSince(before);
        assertThat(attempts).isNotEmpty().allSatisfy(a -> {
            assertThat(a.endpoint()).isEqualTo("127.0.0.1:" + TestDatabaseGuard.PORT);
            assertThat(a.reason()).isEqualTo(L0Registry.Reason.DENY_NO_TOKEN);
            assertThat(a.superConnectCalled()).isFalse();
        });
    }

    /**
     * ORD-3-pos (หลักฐานแบบ test-only): ก่อน DataSource initialization เสร็จ (before-init ซึ่งอยู่ก่อน L2 after-init)
     * pool ยังไม่เริ่ม และไม่มี attempt ของ pool ที่ seal ก่อนหรือ ณ sealSeq — ไม่ใช่การวัด ณ จุดที่ L2 ตรวจโดยตรง
     */
    @Test
    @Timeout(60)
    void ord3pos_poolIsNotStartedBeforeL2AndFirstConnectionComesAfterSeal() {
        String testDb = "127.0.0.1:" + TestDatabaseGuard.PORT;
        ORD3POS_OBSERVED.set(null);
        long before = L0Registry.currentSeq();
        try (ConfigurableApplicationContext ctx = start(PoolObservedBeforeL2.class)) {
            TestDatabaseGuardContextCustomizerFactory.State state = ctx.getBean(
                    TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
            PoolObservation observed = ORD3POS_OBSERVED.get();
            assertThat(observed).as("before-init observer ทำงาน").isNotNull();
            assertThat(observed.poolMxBeanNull()).as("getHikariPoolMXBean() == null ก่อน L2").isTrue();
            assertThat(observed.running()).as("isRunning() == false ก่อน L2").isFalse();
            assertThat(observed.l0Seq()).as("observer เกิดก่อน seal").isLessThanOrEqualTo(state.sealSeq());

            List<L0Registry.Attempt> sealedPool = L0Registry.attemptsSince(before).stream()
                    .filter(a -> state.poolName().equals(a.poolName())).toList();
            System.out.println("ORD-3-pos sealSeq=" + state.sealSeq() + " observerSeq=" + observed.l0Seq() + " sealedPoolAttempts=" + sealedPool);
            assertThat(sealedPool).isNotEmpty();
            assertThat(sealedPool).as("ไม่มี attempt ของ pool ที่ seal ก่อนหรือ ณ sealSeq")
                    .noneMatch(a -> a.seq() <= state.sealSeq());
            assertThat(sealedPool).allSatisfy(a -> {
                assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
                assertThat(a.superConnectCalled()).isTrue();
                assertThat(a.endpoint()).isEqualTo(testDb);
            });
            long firstAllowed = sealedPool.stream().mapToLong(L0Registry.Attempt::seq).min().orElseThrow();
            assertThat(firstAllowed).isGreaterThan(state.sealSeq());
        }
    }

    /**
     * ORD-10b: ลำดับจริงจาก seq ของ L0 — canary (DENY_NO_TOKEN ไปที่ probe ของตัวเอง) ทั้งหมดอยู่ ณ หรือก่อน sealSeq
     * attempt ของ pool ที่ seal ทั้งหมดอยู่หลัง sealSeq และ TCP จริงทุกครั้งเป็นของ pool ที่ seal ไปที่ test DB
     */
    @Test
    @Timeout(60)
    void ord10b_canaryPrecedesSealAndEveryTcpAfterSealBelongsToTheSealedPool() throws Exception {
        String testDb = "127.0.0.1:" + TestDatabaseGuard.PORT;
        long before = L0Registry.currentSeq();
        try (ConfigurableApplicationContext ctx = start(DataSourceOnly.class)) {
            TestDatabaseGuardContextCustomizerFactory.State state = ctx.getBean(
                    TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
            try (Connection c = ctx.getBean(DataSource.class).getConnection(); Statement st = c.createStatement()) {
                st.execute("SELECT 1");
            }
            List<L0Registry.Attempt> attempts = L0Registry.attemptsSince(before);
            System.out.println("ORD-10b sealSeq=" + state.sealSeq() + " pool=" + state.poolName() + " attempts=" + attempts);

            List<L0Registry.Attempt> canary = attempts.stream().filter(a -> a.reason() == L0Registry.Reason.DENY_NO_TOKEN).toList();
            List<L0Registry.Attempt> sealedPool = attempts.stream().filter(a -> state.poolName().equals(a.poolName())).toList();
            assertThat(attempts).as("มีแค่ canary กับ pool ที่ seal")
                    .allMatch(a -> canary.contains(a) || sealedPool.contains(a));

            assertThat(canary).as("L2 canary").isNotEmpty().allSatisfy(a -> {
                assertThat(a.endpoint()).isNotEqualTo(testDb);
                assertThat(a.superConnectCalled()).isFalse();
                assertThat(a.poolName()).isNull();
                assertThat(a.seq()).isLessThanOrEqualTo(state.sealSeq());
            });
            assertThat(sealedPool).isNotEmpty().allSatisfy(a -> {
                assertThat(a.seq()).isGreaterThan(state.sealSeq());
                assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
                assertThat(a.superConnectCalled()).isTrue();
                assertThat(a.endpoint()).isEqualTo(testDb);
            });
            long lastCanary = canary.stream().mapToLong(L0Registry.Attempt::seq).max().orElseThrow();
            long firstSealed = sealedPool.stream().mapToLong(L0Registry.Attempt::seq).min().orElseThrow();
            assertThat(lastCanary).isLessThan(firstSealed);
            assertThat(attempts.stream().filter(L0Registry.Attempt::superConnectCalled))
                    .as("TCP จริงทุกครั้งเป็นของ pool ที่ seal").allSatisfy(a -> assertThat(sealedPool).contains(a));
        }
    }

    /** ข้อความของ guard ต้องอยู่ใน exception chain (cause / nextException) — ไม่ใช่แค่ "context ล้ม" */
    static void assertGuardMessage(Throwable e, String... fragments) {
        String chain = describeChain(e);
        boolean found = exceptionChain(e).stream().anyMatch(t -> {
            String message = String.valueOf(t.getMessage());
            for (String fragment : fragments) {
                if (!message.contains(fragment)) {
                    return false;
                }
            }
            return true;
        });
        assertThat(found).as("ต้องมี exception ที่ข้อความมี %s ใน chain: %s", List.of(fragments), chain).isTrue();
    }

    @Test
    @Timeout(60)
    void ord2_l2SeesUrlChangedByConnectionDetailsAfterL1() {
        long before = L0Registry.currentSeq();
        assertThatThrownBy(() -> start(OverriddenConnectionDetails.class).close()).hasStackTraceContaining("AUOYOO_GUARD_L2");
        assertThat(tcpAttemptsSince(before)).isEmpty();
    }

    /** ORD-5: ห้าม override socketFactory ผ่าน dataSourceProperties */
    @Test
    @Timeout(60)
    void ord5_l2RejectsSocketFactoryOverride() {
        long before = L0Registry.currentSeq();
        assertThatThrownBy(() -> start(DataSourceOnly.class,
                "--spring.datasource.hikari.data-source-properties.socketFactory=javax.net.SocketFactory").close())
                .hasStackTraceContaining("AUOYOO_GUARD_L2");
        assertThat(tcpAttemptsSince(before)).isEmpty();
    }

    /** ORD-7: dataSourceClassName ทำให้ jdbcUrl ไม่ถูกใช้ -> ปฏิเสธ */
    @Test
    @Timeout(60)
    void ord7_l2RejectsDataSourceClassName() {
        long before = L0Registry.currentSeq();
        assertThatThrownBy(() -> start(DataSourceOnly.class,
                "--spring.datasource.hikari.data-source-class-name=org.postgresql.ds.PGSimpleDataSource").close())
                .hasStackTraceContaining("AUOYOO_GUARD_L2");
        assertThat(tcpAttemptsSince(before)).isEmpty();
    }

    /** ORD-4 + ORD-15: pool ที่ seal แล้วเปลี่ยน URL ไม่ได้ และทุก TCP ที่ได้รับอนุญาตเป็นของ pool นี้ */
    @Test
    @Timeout(60)
    void ord4_ord15_sealedPoolIsImmutableAndOwnsEveryAllowedConnection() throws Exception {
        long before = L0Registry.currentSeq();
        try (ConfigurableApplicationContext ctx = start(DataSourceOnly.class)) {
            TestDatabaseGuardContextCustomizerFactory.State state = ctx.getBean(
                    TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
            HikariDataSource sealed = state.sealed();
            assertThat(sealed).isNotNull();
            assertThat(sealed.isRunning()).isTrue();
            assertThatThrownBy(() -> sealed.setJdbcUrl("jdbc:postgresql://127.0.0.1:5432/x")).isInstanceOf(IllegalStateException.class);

            List<L0Registry.Attempt> allowed = tcpAttemptsSince(before);
            assertThat(allowed).isNotEmpty().allSatisfy(a -> {
                assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
                assertThat(a.poolName()).isEqualTo(state.poolName());
                assertThat(a.endpoint()).isEqualTo("127.0.0.1:" + TestDatabaseGuard.PORT);
            });
            // ยืนยันข้อสรุปจาก bytecode: pgjdbc เปิด socket ใน thread ของตัวเอง (บันทึกไว้ดูในรายงาน)
            System.out.println("ORD-15 threads: " + allowed.stream().map(L0Registry.Attempt::thread).distinct().toList());
        }
    }

    /** ORD-8: เปลี่ยน user หลัง seal (setter นี้ไม่ถูก seal) -> connection ใหม่ถูก L3 ปฏิเสธ */
    @Test
    @Timeout(90)
    void ord8_userChangedAfterSealIsRejectedByL3() throws Exception {
        try (ConfigurableApplicationContext ctx = start(DataSourceOnly.class, "--spring.datasource.hikari.connection-timeout=3000")) {
            HikariDataSource sealed = ctx.getBean(TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME,
                    TestDatabaseGuardContextCustomizerFactory.State.class).sealed();
            sealed.setUsername(DECOY_USER);
            sealed.setPassword(DECOY_PASSWORD);
            sealed.getHikariPoolMXBean().softEvictConnections();
            assertThatThrownBy(() -> {
                try (Connection ignored = sealed.getConnection()) {
                    // ไม่ควรได้ connection
                }
            }).isInstanceOf(SQLException.class)
                    .satisfies(e -> {
                        System.out.println("ORD-8 chain: " + describeChain(e));
                        assertThat(hasGuardRejection(e, GuardSql.WRONG_USER))
                                .as("ต้องมี SQLException SQLSTATE P0001 '%s' ใน chain: %s", GuardSql.WRONG_USER, describeChain(e))
                                .isTrue();
                    });
        }
    }

    /** เดินทั้ง getCause() และ SQLException.getNextException() — กันวนซ้ำด้วยการจำ instance ที่เจอแล้ว */
    static List<Throwable> exceptionChain(Throwable root) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> pending = new ArrayDeque<>();
        List<Throwable> chain = new ArrayList<>();
        pending.add(root);
        while (!pending.isEmpty()) {
            Throwable t = pending.poll();
            if (!seen.add(t)) {
                continue;
            }
            chain.add(t);
            if (t.getCause() != null) {
                pending.add(t.getCause());
            }
            if (t instanceof SQLException sql && sql.getNextException() != null) {
                pending.add(sql.getNextException());
            }
        }
        return chain;
    }

    private static boolean hasGuardRejection(Throwable root, String guardMessage) {
        return exceptionChain(root).stream().anyMatch(t -> t instanceof SQLException sql
                && "P0001".equals(sql.getSQLState())
                && sql.getMessage() != null && sql.getMessage().contains(guardMessage));
    }

    static String describeChain(Throwable root) {
        return exceptionChain(root).stream()
                .map(t -> t.getClass().getName() + (t instanceof SQLException sql ? "[" + sql.getSQLState() + "]" : "")
                        + ": " + String.valueOf(t.getMessage()).lines().findFirst().orElse(""))
                .toList().toString();
    }

    /** L3-T9a: init SQL ของ pool ที่ seal ต้องเท่ากับ GuardSql.forTestDatabase() ทุกตัวอักษร */
    @Test
    @Timeout(60)
    void l3t9a_sealedPoolInitSqlIsExactlyTheGuardSql() {
        try (ConfigurableApplicationContext ctx = start(DataSourceOnly.class)) {
            HikariDataSource sealed = sealedPool(ctx);
            assertThat(sealed.getConnectionInitSql()).isEqualTo(GuardSql.forTestDatabase());
        }
    }

    /** L3-T9b: ตั้ง connection-init-sql เองแล้ว L2 ต้องเขียนทับด้วย guard SQL (ปิด L3 ด้วย config ไม่ได้) */
    @Test
    @Timeout(60)
    void l3t9b_initSqlPropertyIsOverwrittenByL2() {
        try (ConfigurableApplicationContext ctx = start(DataSourceOnly.class, "--spring.datasource.hikari.connection-init-sql=SELECT 1")) {
            assertThat(ctx.getEnvironment().getProperty("spring.datasource.hikari.connection-init-sql")).isEqualTo("SELECT 1");
            assertThat(sealedPool(ctx).getConnectionInitSql()).isEqualTo(GuardSql.forTestDatabase());
        }
    }

    /** ORD-9a: ห่อด้วย proxy ที่ unwrap ไม่ได้ -> ปฏิเสธที่ L2-final (ContextRefreshedEvent -> verifyFinal) */
    @Test
    @Timeout(60)
    void ord9a_opaqueProxyIsRejectedAtL2Final() {
        long before = L0Registry.currentSeq();
        try {
            assertThatThrownBy(() -> start(OpaqueWrapper.class).close())
                    .hasStackTraceContaining("TestDatabaseGuardContextCustomizerFactory$State.verifyFinal")
                    .satisfies(e -> assertGuardMessage(e, "AUOYOO_GUARD_L2 DataSource ไม่ใช่ HikariDataSource",
                            OpaqueDataSource.class.getName()));
            assertThat(ORD9A_RAW.get()).as("L2 seal pool ตัวจริงก่อนถูกห่อ").isNotNull();
            // Spring ลงทะเบียน instance ตัวจริง (ก่อนถูกห่อ) ไว้ destroy -> context ล้มแล้ว pool ที่ seal ถูกปิดแล้ว
            assertThat(ORD9A_RAW.get().isClosed()).as("Spring ปิด pool ที่ seal เมื่อ context ล้ม").isTrue();
            // หลักฐานว่า L2 seal จริง: มี TCP ALLOWED จาก pool auoyoo-test-* ไปที่ 127.0.0.1:55432
            assertThat(assertTcpOnlyFromSealedPools(before)).isNotEmpty();
        } finally {
            closeQuietly(ORD9A_RAW);
        }
    }

    /** ORD-9b: แทนที่ด้วย Hikari ตัวใหม่ที่ไม่มี token -> ปฏิเสธที่ L2-final และตัวแบบเดียวกันต่อ DB ไม่ได้ (L0) */
    @Test
    @Timeout(60)
    void ord9b_replacementPoolIsRejectedAtL2FinalAndCannotConnect() {
        long before = L0Registry.currentSeq();
        try {
            assertThatThrownBy(() -> start(ReplacedDataSource.class).close())
                    .hasStackTraceContaining("TestDatabaseGuardContextCustomizerFactory$State.verifyFinal")
                    .satisfies(e -> assertGuardMessage(e, "AUOYOO_GUARD_L2_FINAL DataSource 'dataSource' ไม่ใช่ pool ที่ seal ไว้"));
            assertThat(ORD9B_RAW.get()).as("L2 seal pool ตัวจริงก่อนถูกแทนที่").isNotNull();
            assertThat(ORD9B_REPLACEMENT.get()).isNotNull();
            assertThat(assertTcpOnlyFromSealedPools(before)).isNotEmpty();

            // ตัวแทนที่แบบเดียวกัน (ตัวใน context ถูกปิดไปพร้อม context แล้ว) — ต้องถูก L0 ปฏิเสธก่อน TCP
            long beforeUse = L0Registry.currentSeq();
            try (HikariDataSource sameAsReplacement = unsealedReplacementLike(ORD9B_RAW.get())) {
                assertThatThrownBy(() -> {
                    try (Connection ignored = sameAsReplacement.getConnection()) {
                        // ไม่ควรได้ connection
                    }
                }).satisfies(e -> assertGuardMessage(e, "AUOYOO_GUARD_L0 DENY_NO_TOKEN"));
            }
            List<L0Registry.Attempt> useAttempts = L0Registry.attemptsSince(beforeUse);
            assertThat(useAttempts).isNotEmpty().allSatisfy(a -> {
                assertThat(a.reason()).isEqualTo(L0Registry.Reason.DENY_NO_TOKEN);
                assertThat(a.superConnectCalled()).isFalse();
            });
        } finally {
            closeQuietly(ORD9B_RAW);
            closeQuietly(ORD9B_REPLACEMENT);
        }
    }

    /** ORD-12: DelegatingDataSource ที่ unwrap กลับไปที่ pool ที่ seal ได้ -> context ขึ้นได้และใช้ pool ตัวเดิม */
    @Test
    @Timeout(60)
    void ord12_unwrappableDelegatingProxyIsAccepted() throws Exception {
        long before = L0Registry.currentSeq();
        try (ConfigurableApplicationContext ctx = start(DelegatingWrapper.class)) {
            TestDatabaseGuardContextCustomizerFactory.State state = ctx.getBean(
                    TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
            DataSource exposed = ctx.getBean(DataSource.class);
            assertThat(exposed).isInstanceOf(DelegatingDataSource.class);
            assertThat(exposed.unwrap(HikariDataSource.class)).isSameAs(state.sealed()).isSameAs(ORD12_RAW.get());
            try (Connection c = exposed.getConnection(); Statement st = c.createStatement();
                 java.sql.ResultSet rs = st.executeQuery("SELECT current_database()")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo(TestDatabaseGuard.DATABASE);
            }
            assertThat(assertTcpOnlyFromSealedPools(before)).isNotEmpty()
                    .allSatisfy(a -> assertThat(a.poolName()).isEqualTo(state.poolName()));
        } finally {
            closeQuietly(ORD12_RAW);
        }
    }

    private static HikariDataSource sealedPool(ConfigurableApplicationContext ctx) {
        HikariDataSource sealed = ctx.getBean(TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME,
                TestDatabaseGuardContextCustomizerFactory.State.class).sealed();
        assertThat(sealed).isNotNull();
        return sealed;
    }

    /** ORD-14: cancel request ใช้ socket factory เดิม (token เดิม) จึงผ่าน L0 */
    @Test
    @Timeout(60)
    void ord14_queryCancelUsesTheSealedPoolToken() throws Exception {
        try (ConfigurableApplicationContext ctx = start(DataSourceOnly.class)) {
            TestDatabaseGuardContextCustomizerFactory.State state = ctx.getBean(
                    TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
            long before = L0Registry.currentSeq();
            try (Connection c = state.sealed().getConnection(); Statement st = c.createStatement()) {
                st.setQueryTimeout(1);
                assertThatThrownBy(() -> st.execute("SELECT pg_sleep(5)")).isInstanceOf(SQLException.class);
            }
            assertThat(tcpAttemptsSince(before)).isNotEmpty()
                    .allSatisfy(a -> assertThat(a.poolName()).isEqualTo(state.poolName()));
        }
    }
}
