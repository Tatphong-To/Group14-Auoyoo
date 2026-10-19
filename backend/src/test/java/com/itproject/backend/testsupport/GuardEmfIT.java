package com.itproject.backend.testsupport;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 2E-2 — EMF guard (ก่อน Hibernate bootstrap) กับ JPA จริง: ต้องมี test DB (scripts/test-db.ps1 -Fixture seeded-synthetic)
 * context เล็ก: DataSourceAutoConfiguration + LocalContainerEntityManagerFactoryBean ของเทสต์ (ไม่ใช้ JPA auto-config ของ Boot)
 * EMF-POS กับ ORD-13 ใช้ config แบบเดียวกัน (emfFor) ต่างกันแค่ DataSource ที่ส่งให้ EMF
 * Surefire ไม่รันไฟล์ *IT โดยอัตโนมัติ: รันด้วย mvnw test -Dtest=GuardEmfIT
 */
class GuardEmfIT {

    /** config เดียวกันทั้งสองเคส — ไม่ validate schema (ทดสอบ guard ไม่ใช่ mapping) */
    static LocalContainerEntityManagerFactoryBean emfFor(DataSource dataSource) {
        LocalContainerEntityManagerFactoryBean emf = new LocalContainerEntityManagerFactoryBean();
        emf.setPersistenceUnitName("auoyoo-guard-emf-test");
        emf.setDataSource(dataSource);
        emf.setPackagesToScan("com.itproject.backend.entity");
        emf.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        emf.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "none",
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect"));
        return emf;
    }

    /** EMF-POS: EMF ใช้ DataSource ที่ L2 seal แล้ว */
    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class SealedEmf {

        @Bean
        LocalContainerEntityManagerFactoryBean emf(DataSource dataSource) {
            return emfFor(dataSource);
        }
    }

    /** ORD-10c: seq ของ L0 ณ จุดที่ EMF initialization เสร็จ (after-init ของ LocalContainerEntityManagerFactoryBean) */
    static final AtomicLong ORD10C_EMF_INIT_DONE_SEQ = new AtomicLong(-1);

    /**
     * ORD-10c: config เดียวกับ EMF-POS (SealedEmf) + marker ที่อ่าน L0Registry.currentSeq() อย่างเดียว
     * (ไม่เรียก getConnection() และไม่สร้าง connection ใด ๆ) หลัง afterPropertiesSet = Hibernate bootstrap เสร็จ
     */
    @TestConfiguration(proxyBeanMethods = false)
    @Import(SealedEmf.class)
    static class SealedEmfWithInitMarker {

        @Bean
        static BeanPostProcessor markEmfInitializationDone() {
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof LocalContainerEntityManagerFactoryBean) {
                        ORD10C_EMF_INIT_DONE_SEQ.set(L0Registry.currentSeq());
                    }
                    return bean;
                }
            };
        }
    }

    /** ORD-13a: Hikari ที่ไม่ใช่ bean (ไม่ผ่าน L2 = ไม่มี token, ไม่เคย start) — เก็บไว้ตรวจว่าไม่ถูกใช้และปิดเองใน finally */
    static final AtomicReference<HikariDataSource> ORD13A_UNSEALED = new AtomicReference<>();

    /**
     * ORD-13a: EMF ใช้ HikariDataSource ที่ไม่ได้ seal ไปที่ URL ที่อนุญาต (unwrap ได้ แต่ไม่ใช่ instance ที่ seal)
     * inject DataSource ที่ seal เข้ามาด้วย เพื่อให้ L2 seal ก่อน — สาเหตุที่ล้มจึงเป็น "ไม่ใช่ตัวที่ seal" ไม่ใช่ "ยังไม่มีอะไร seal"
     */
    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class UnsealedHikariEmf {

        @Bean
        LocalContainerEntityManagerFactoryBean emf(DataSource sealedDataSource, Environment environment) {
            assertThat(sealedDataSource).isNotNull();
            HikariDataSource unsealed = new HikariDataSource(); // lazy: ไม่มี pool/connection จนกว่าจะมีคนเรียก getConnection()
            unsealed.setPoolName("ord13a-unsealed-" + UUID.randomUUID());
            unsealed.setJdbcUrl(TestDatabaseGuard.JDBC_URL);
            unsealed.setUsername(TestDatabaseGuard.USERNAME);
            unsealed.setPassword(environment.getProperty("spring.datasource.password"));
            unsealed.setMaximumPoolSize(1);
            unsealed.setInitializationFailTimeout(1);
            unsealed.setConnectionTimeout(2000);
            ORD13A_UNSEALED.set(unsealed);
            return emfFor(unsealed);
        }
    }

    /**
     * ORD-13b: EMF ใช้ DataSource ที่ไม่ใช่ Hikari (SimpleDriverDataSource, ไม่มี token) ไปที่ URL ที่อนุญาต
     * guard ปฏิเสธที่ unwrapHikari ก่อนถึงการเทียบกับตัวที่ seal — เคสนี้จึงไม่ได้ทดสอบข้อความ EMF mismatch
     */
    @TestConfiguration(proxyBeanMethods = false)
    @ImportAutoConfiguration(DataSourceAutoConfiguration.class)
    static class NonHikariEmf {

        @Bean
        LocalContainerEntityManagerFactoryBean emf(DataSource sealedDataSource, Environment environment) {
            assertThat(sealedDataSource).isNotNull();
            return emfFor(new SimpleDriverDataSource(new org.postgresql.Driver(), TestDatabaseGuard.JDBC_URL,
                    TestDatabaseGuard.USERNAME, environment.getProperty("spring.datasource.password")));
        }
    }

    private static final String EMF_GUARD_FRAME = "TestDatabaseGuardContextCustomizerFactory$DataSourceGuard.postProcessBeforeInitialization";

    /** ปฏิเสธก่อน Hibernate bootstrap: ไม่มี frame ของการสร้าง EMF จริง (afterPropertiesSet / buildNativeEntityManagerFactory) */
    private static void assertRejectedBeforeHibernateBootstrap(Throwable e) {
        assertThat(GuardLifecycleIT.describeChain(e)).doesNotContain("HHH");
        for (Throwable t : GuardLifecycleIT.exceptionChain(e)) {
            for (StackTraceElement frame : t.getStackTrace()) {
                assertThat(frame.getClassName() + "." + frame.getMethodName())
                        .doesNotContain("buildNativeEntityManagerFactory")
                        .isNotEqualTo("org.springframework.orm.jpa.AbstractEntityManagerFactoryBean.afterPropertiesSet");
            }
        }
    }

    /**
     * DataSource ที่ไม่ได้ seal ไม่เคยพยายามต่อ test DB และ TCP จริงมีแค่ของ pool ที่ L2 seal
     * แยก L0 canary ของ L2 ออก: canary ต่อไปที่ probe port สุ่มของตัวเองโดยไม่มี token (ตั้งใจให้ถูกปฏิเสธ) ก่อน seal
     */
    private static void assertOnlySealedPoolReachedTheDatabase(long before) {
        String testDb = "127.0.0.1:" + TestDatabaseGuard.PORT;
        List<L0Registry.Attempt> attempts = L0Registry.attemptsSince(before);
        System.out.println("ORD-13 L0 attempts: " + attempts);

        // ไม่มีการพยายามต่อ test DB โดยไม่มี token (= DataSource ที่ไม่ได้ seal ไม่เคยถูกใช้)
        assertThat(attempts).noneMatch(a -> a.reason() == L0Registry.Reason.DENY_NO_TOKEN && a.endpoint().equals(testDb));
        // มีแค่ 2 ชนิด: ALLOWED (pool ที่ seal) และ DENY_NO_TOKEN (canary)
        assertThat(attempts).allMatch(a -> a.reason() == L0Registry.Reason.ALLOWED || a.reason() == L0Registry.Reason.DENY_NO_TOKEN);

        // TCP จริง = ALLOWED ของ pool เดียวที่ L2 seal (token ลงทะเบียนโดย L2 เท่านั้น ชื่อ auoyoo-test-*) ไปที่ test DB
        List<L0Registry.Attempt> tcp = attempts.stream().filter(L0Registry.Attempt::superConnectCalled).toList();
        assertThat(tcp).isNotEmpty().allSatisfy(a -> {
            assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
            assertThat(a.poolName()).startsWith("auoyoo-test-");
            assertThat(a.endpoint()).isEqualTo(testDb);
        });
        assertThat(attempts.stream().filter(a -> a.reason() == L0Registry.Reason.ALLOWED))
                .allSatisfy(a -> assertThat(a.superConnectCalled()).isTrue());
        assertThat(tcp.stream().map(L0Registry.Attempt::poolName).distinct().toList()).as("pool ที่ seal ต้องมีตัวเดียว").hasSize(1);
        long firstSealedConnect = tcp.stream().mapToLong(L0Registry.Attempt::seq).min().orElseThrow();

        // DENY_NO_TOKEN ที่เหลือทั้งหมด = L0 canary ของ L2: ไม่ใช่ test DB, ไม่มี TCP, เกิดก่อน connection แรกของ pool ที่ seal
        List<L0Registry.Attempt> denials = attempts.stream().filter(a -> a.reason() == L0Registry.Reason.DENY_NO_TOKEN).toList();
        assertThat(denials).allSatisfy(a -> {
            assertThat(a.endpoint()).isNotEqualTo(testDb);
            assertThat(a.superConnectCalled()).isFalse();
            assertThat(a.seq()).isLessThan(firstSealedConnect);
        });
    }

    private static BeanCreationException emfCreationFailure(Throwable e) {
        return GuardLifecycleIT.exceptionChain(e).stream()
                .filter(t -> t instanceof BeanCreationException bce && "emf".equals(bce.getBeanName()))
                .map(BeanCreationException.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("ไม่พบ BeanCreationException ของ bean 'emf' ใน chain: "
                        + GuardLifecycleIT.describeChain(e)));
    }

    @Test
    @Timeout(90)
    void emfPos_entityManagerFactoryOnTheSealedPoolStartsAndQueriesTheTestDatabase() {
        long before = L0Registry.currentSeq();
        try (ConfigurableApplicationContext ctx = GuardLifecycleIT.start(SealedEmf.class)) {
            TestDatabaseGuardContextCustomizerFactory.State state = ctx.getBean(
                    TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
            EntityManagerFactory emf = ctx.getBean(EntityManagerFactory.class);
            EntityManager em = emf.createEntityManager();
            try {
                Number products = (Number) em.createNativeQuery("SELECT count(*) FROM public.products").getSingleResult();
                assertThat(products.longValue()).isEqualTo(5);
            } finally {
                em.close();
            }
            List<L0Registry.Attempt> tcp = L0Registry.attemptsSince(before).stream()
                    .filter(L0Registry.Attempt::superConnectCalled).toList();
            assertThat(tcp).isNotEmpty().allSatisfy(a -> {
                assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
                assertThat(a.poolName()).isEqualTo(state.poolName());
                assertThat(a.endpoint()).isEqualTo("127.0.0.1:" + TestDatabaseGuard.PORT);
            });
        }
    }

    /**
     * ORD-10c: pool ถูก seal ก่อน EMF initialization เสร็จ — sealSeq < ALLOWED แรกของ pool ที่ seal <= marker ตอน EMF init เสร็จ
     * (marker = seq ล่าสุดที่ L0 แจกไปแล้ว ณ ตอนนั้น จึง attempt ที่ seq <= marker เกิดก่อนหรือ ณ จุดนั้น)
     */
    @Test
    @Timeout(90)
    void ord10c_poolIsSealedBeforeEntityManagerFactoryInitializationCompletes() {
        String testDb = "127.0.0.1:" + TestDatabaseGuard.PORT;
        ORD10C_EMF_INIT_DONE_SEQ.set(-1);
        long before = L0Registry.currentSeq();
        try (ConfigurableApplicationContext ctx = GuardLifecycleIT.start(SealedEmfWithInitMarker.class)) {
            TestDatabaseGuardContextCustomizerFactory.State state = ctx.getBean(
                    TestDatabaseGuardContextCustomizerFactory.State.BEAN_NAME, TestDatabaseGuardContextCustomizerFactory.State.class);
            long emfInitDone = ORD10C_EMF_INIT_DONE_SEQ.get();
            assertThat(emfInitDone).as("marker ของ EMF initialization ถูกบันทึก").isGreaterThanOrEqualTo(0);

            EntityManager em = ctx.getBean(EntityManagerFactory.class).createEntityManager();
            try {
                Number products = (Number) em.createNativeQuery("SELECT count(*) FROM public.products").getSingleResult();
                assertThat(products.longValue()).isEqualTo(5);
            } finally {
                em.close();
            }

            List<L0Registry.Attempt> attempts = L0Registry.attemptsSince(before);
            List<L0Registry.Attempt> sealedPool = attempts.stream().filter(a -> state.poolName().equals(a.poolName())).toList();
            System.out.println("ORD-10c sealSeq=" + state.sealSeq() + " emfInitDoneSeq=" + emfInitDone
                    + " pool=" + state.poolName() + " attempts=" + attempts);
            assertThat(sealedPool).isNotEmpty().allSatisfy(a -> {
                assertThat(a.seq()).isGreaterThan(state.sealSeq());
                assertThat(a.reason()).isEqualTo(L0Registry.Reason.ALLOWED);
                assertThat(a.superConnectCalled()).isTrue();
                assertThat(a.endpoint()).isEqualTo(testDb);
            });
            long firstSealed = sealedPool.stream().mapToLong(L0Registry.Attempt::seq).min().orElseThrow();
            assertThat(state.sealSeq()).as("seal เริ่มก่อน EMF init เสร็จ").isLessThan(emfInitDone);
            assertThat(firstSealed).as("connection แรกของ pool ที่ seal เกิดก่อนหรือ ณ marker ของ EMF init")
                    .isGreaterThan(state.sealSeq()).isLessThanOrEqualTo(emfInitDone);
            assertThat(attempts.stream().filter(L0Registry.Attempt::superConnectCalled))
                    .as("TCP จริงทุกครั้งเป็นของ pool ที่ seal ไปที่ test DB").allSatisfy(a -> {
                        assertThat(a.poolName()).isEqualTo(state.poolName());
                        assertThat(a.endpoint()).isEqualTo(testDb);
                    });
            assertThat(attempts).as("นอกจาก pool ที่ seal มีได้แค่ canary ของ L2")
                    .allSatisfy(a -> assertThat(state.poolName().equals(a.poolName())
                            || (a.reason() == L0Registry.Reason.DENY_NO_TOKEN && !a.endpoint().equals(testDb)
                                && !a.superConnectCalled() && a.seq() <= state.sealSeq())).isTrue());
        }
    }

    /** ORD-13a: EMF guard ปฏิเสธ Hikari ที่ไม่ได้ seal ด้วยข้อความ EMF mismatch ก่อน Hibernate bootstrap */
    @Test
    @Timeout(90)
    void ord13a_entityManagerFactoryOnAnUnsealedHikariPoolIsRejectedBeforeHibernateBootstrap() {
        long before = L0Registry.currentSeq();
        ORD13A_UNSEALED.set(null);
        try {
            assertThatThrownBy(() -> GuardLifecycleIT.start(UnsealedHikariEmf.class).close())
                    .hasStackTraceContaining(EMF_GUARD_FRAME)
                    .satisfies(e -> {
                        GuardLifecycleIT.assertGuardMessage(e,
                                "AUOYOO_GUARD_L2 EntityManagerFactory 'emf' ไม่ได้ใช้ DataSource ที่ seal แล้ว");
                        emfCreationFailure(e);
                        assertRejectedBeforeHibernateBootstrap(e);
                    });
            HikariDataSource unsealed = ORD13A_UNSEALED.get();
            assertThat(unsealed).as("EMF ได้รับ Hikari ที่ไม่ได้ seal จริง").isNotNull();
            assertThat(unsealed.isRunning()).as("pool ที่ไม่ได้ seal ไม่เคยเริ่ม (ไม่มี connection)").isFalse();
            assertThat(unsealed.getHikariPoolMXBean()).isNull();
            assertOnlySealedPoolReachedTheDatabase(before);
        } finally {
            HikariDataSource unsealed = ORD13A_UNSEALED.getAndSet(null);
            if (unsealed != null) {
                unsealed.close();
            }
        }
    }

    /** ORD-13b: DataSource ที่ไม่ใช่ Hikari ถูกปฏิเสธที่ unwrapHikari ภายใน EMF guard (ไม่ใช่การทดสอบข้อความ EMF mismatch) */
    @Test
    @Timeout(90)
    void ord13b_entityManagerFactoryOnANonHikariDataSourceIsRejectedBeforeHibernateBootstrap() {
        long before = L0Registry.currentSeq();
        assertThatThrownBy(() -> GuardLifecycleIT.start(NonHikariEmf.class).close())
                .hasStackTraceContaining(EMF_GUARD_FRAME)
                .hasStackTraceContaining("TestDatabaseGuardContextCustomizerFactory.unwrapHikari")
                .satisfies(e -> {
                    GuardLifecycleIT.assertGuardMessage(e,
                            "AUOYOO_GUARD_L2 DataSource ไม่ใช่ HikariDataSource: " + SimpleDriverDataSource.class.getName());
                    assertThat(emfCreationFailure(e).getMessage())
                            .contains("AUOYOO_GUARD_L2 DataSource ไม่ใช่ HikariDataSource: " + SimpleDriverDataSource.class.getName());
                    assertRejectedBeforeHibernateBootstrap(e);
                });
        assertOnlySealedPoolReachedTheDatabase(before);
    }
}
