package com.itproject.backend.testsupport;

import com.zaxxer.hikari.HikariDataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.BeanInitializationException;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ApplicationContext;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.core.env.Environment;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;
import org.springframework.test.context.MergedContextConfiguration;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * L2 — ตรวจ DataSource ตัวจริงหลัง Spring bind ค่าครบ (after-init) แล้ว seal ก่อนจะมี connection แรก
 * ลงทะเบียนกับทุก Spring test context ผ่าน spring.factories (ไม่พึ่ง component scan และไม่พึ่งลำดับของ BeanPostProcessor)
 *   1) unwrap ให้ได้ HikariDataSource, pool ต้องยังไม่เริ่ม, ห้าม dataSourceClassName/DataSource/JNDI, driver = pgjdbc
 *   2) URL/user ผ่าน allow-list เดียวกับ L1, dataSourceProperties มีได้แค่ ApplicationName, initializationFailTimeout > 0
 *   3) L0 canary กับ driver ตัวที่ pool จะใช้ (ต้องได้ REFUSED_BEFORE_TCP)
 *   4) ใส่ token ของ L0 + เขียนทับ connectionInitSql (L3) แล้ว getConnection() -> pool เริ่ม = URL/driver properties ถูก seal
 * EMF guard: ก่อน Hibernate bootstrap ตรวจว่า EntityManagerFactory ใช้ DataSource ตัวที่ seal แล้ว
 * L2-final (ContextRefreshedEvent + TestDatabaseGuardListener) เป็นแค่การตรวจย้อนหลัง — การป้องกันจริงคือ L0 token + L3
 */
public class TestDatabaseGuardContextCustomizerFactory implements ContextCustomizerFactory {

    private static final Logger log = LoggerFactory.getLogger(TestDatabaseGuardContextCustomizerFactory.class);

    private static final GuardCustomizer CUSTOMIZER = new GuardCustomizer();

    @Override
    public ContextCustomizer createContextCustomizer(Class<?> testClass, List<ContextConfigurationAttributes> configAttributes) {
        return CUSTOMIZER;
    }

    /** สำหรับเทสต์ที่สร้าง context เองด้วย SpringApplicationBuilder (ไม่ผ่าน TestContext) */
    public static ApplicationContextInitializer<ConfigurableApplicationContext> initializer() {
        return TestDatabaseGuardContextCustomizerFactory::install;
    }

    static void install(ConfigurableApplicationContext context) {
        State state = new State(context.getEnvironment());
        context.getBeanFactory().registerSingleton(State.BEAN_NAME, state);
        context.getBeanFactory().addBeanPostProcessor(new DataSourceGuard(state));
        context.addApplicationListener(new ApplicationListener<ContextRefreshedEvent>() {
            @Override
            public void onApplicationEvent(ContextRefreshedEvent event) {
                if (event.getApplicationContext() == context) {
                    state.verifyFinal(context);
                }
            }
        });
    }

    /** ใช้ตัวเดียวกันทุก test class -> context cache key เหมือนเดิม */
    private static final class GuardCustomizer implements ContextCustomizer {

        @Override
        public void customizeContext(ConfigurableApplicationContext context, MergedContextConfiguration mergedConfig) {
            install(context);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof GuardCustomizer;
        }

        @Override
        public int hashCode() {
            return GuardCustomizer.class.hashCode();
        }
    }

    /** สถานะของ guard ต่อ 1 context (bean ชื่อ BEAN_NAME) */
    public static final class State {

        public static final String BEAN_NAME = "auoyooTestDatabaseGuardState";

        private final Environment environment;
        private volatile HikariDataSource sealed;
        private volatile String poolName;
        private volatile long sealSeq = -1;

        State(Environment environment) {
            this.environment = environment;
        }

        public HikariDataSource sealed() {
            return sealed;
        }

        public String poolName() {
            return poolName;
        }

        /** L0Registry seq ก่อนเริ่ม seal — connection ที่ได้ ALLOWED ของ pool นี้ต้องมี seq มากกว่านี้ */
        public long sealSeq() {
            return sealSeq;
        }

        /** L2-final (ตรวจย้อนหลัง): DataSource ทุก bean ต้อง unwrap แล้วเป็น instance ที่ seal ไว้ */
        public void verifyFinal(ApplicationContext context) {
            Map<String, DataSource> dataSources = context.getBeansOfType(DataSource.class);
            if (dataSources.isEmpty()) {
                return;
            }
            if (sealed == null) {
                throw new IllegalStateException("AUOYOO_GUARD_L2_FINAL มี DataSource แต่ไม่มี pool ที่ seal: " + dataSources.keySet());
            }
            dataSources.forEach((name, ds) -> {
                if (unwrapHikari(ds) != sealed) {
                    throw new IllegalStateException("AUOYOO_GUARD_L2_FINAL DataSource '" + name + "' ไม่ใช่ pool ที่ seal ไว้");
                }
            });
        }
    }

    static final class DataSourceGuard implements BeanPostProcessor {

        private final State state;

        DataSourceGuard(State state) {
            this.state = state;
        }

        /** EMF guard — ก่อน afterPropertiesSet() ซึ่งเป็นจุดที่ Hibernate bootstrap และต่อ DB */
        @Override
        public Object postProcessBeforeInitialization(Object bean, String beanName) {
            if (bean instanceof LocalContainerEntityManagerFactoryBean emf) {
                DataSource ds = emf.getDataSource();
                if (ds == null || state.sealed == null || unwrapHikari(ds) != state.sealed) {
                    throw new BeanInitializationException("AUOYOO_GUARD_L2 EntityManagerFactory '" + beanName
                            + "' ไม่ได้ใช้ DataSource ที่ seal แล้ว");
                }
            }
            return bean;
        }

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof DataSource ds) {
                guard(ds, beanName);
            }
            return bean;
        }

        private void guard(DataSource ds, String beanName) {
            HikariDataSource hikari;
            try {
                hikari = unwrapHikari(ds);
            } catch (IllegalStateException e) {
                throw new BeanInitializationException(e.getMessage(), e);
            }
            if (state.sealed != null) {
                if (hikari == state.sealed) {
                    return; // bean ที่ห่อ pool ตัวเดิม
                }
                throw new BeanInitializationException("AUOYOO_GUARD_L2 มี DataSource ตัวที่สอง '" + beanName + "' — อนุญาตแค่ pool เดียว");
            }

            List<String> problems = new ArrayList<>();
            if (hikari.getHikariPoolMXBean() != null || hikari.isRunning()) {
                problems.add("pool เริ่มทำงานก่อนถึง L2");
            }
            if (hikari.getDataSourceClassName() != null || hikari.getDataSource() != null || hikari.getDataSourceJNDI() != null) {
                problems.add("ห้ามใช้ dataSourceClassName / DataSource / JNDI (ปลายทางจะไม่ใช่ jdbcUrl)");
            }
            String driverClass = hikari.getDriverClassName();
            if (driverClass != null && !"org.postgresql.Driver".equals(driverClass)) {
                problems.add("driver ต้องเป็น org.postgresql.Driver");
            }
            problems.addAll(TestDatabaseGuard.validate(hikari.getJdbcUrl(), hikari.getUsername(),
                    state.environment.getProperty("DB_PORT"), state.environment.getProperty("DB_NAME")));
            hikari.getDataSourceProperties().forEach((key, value) -> {
                if (!"ApplicationName".equals(key) || !TestDatabaseGuard.APPLICATION_NAME.equals(value)) {
                    problems.add("dataSourceProperties มี key ที่ไม่อนุญาต: " + key);
                }
            });
            if (hikari.getInitializationFailTimeout() <= 0) {
                problems.add("initializationFailTimeout ต้อง > 0 (<= 0 ทำให้ pool เริ่มได้โดยไม่ตรวจ connection แรก)");
            }
            if (!problems.isEmpty()) {
                throw new BeanInitializationException("AUOYOO_GUARD_L2 ปฏิเสธ DataSource '" + beanName + "': " + String.join("; ", problems));
            }

            Driver driver;
            try {
                driver = DriverManager.getDriver(hikari.getJdbcUrl());
            } catch (SQLException e) {
                throw new BeanInitializationException("AUOYOO_GUARD_L2 หา pgjdbc driver ไม่เจอ", e);
            }
            L0Registry.CanaryResult canary = L0Registry.runCanary(driver, null);
            if (canary.outcome() != L0Registry.Outcome.REFUSED_BEFORE_TCP) {
                throw new BeanInitializationException("AUOYOO_GUARD_L2 L0 canary ไม่ผ่าน (" + canary.outcome() + "): " + canary.detail());
            }

            String name = "auoyoo-test-" + UUID.randomUUID();
            String token = L0Registry.registerNewToken(name);
            hikari.setPoolName(name);
            hikari.addDataSourceProperty("socketFactory", GuardSocketFactory.class.getName());
            hikari.addDataSourceProperty(GuardSocketFactory.TOKEN_PROPERTY, token);
            hikari.addDataSourceProperty("ApplicationName", TestDatabaseGuard.APPLICATION_NAME);
            hikari.setConnectionInitSql(GuardSql.forTestDatabase());

            long before = L0Registry.currentSeq();
            try (Connection ignored = hikari.getConnection()) {
                // pool เริ่ม + connection แรกผ่าน L0 (token) และ L3 (init SQL) แล้ว — HikariConfig ถูก seal
            } catch (SQLException e) {
                throw new BeanInitializationException("AUOYOO_GUARD_L2 seal ไม่สำเร็จ (ดู L0/L3 ใน cause)", e);
            }
            state.sealSeq = before;
            state.poolName = name;
            state.sealed = hikari;
            log.info("AUOYOO_GUARD_L2 sealed test DataSource '{}' as pool {}", beanName, name);
        }
    }

    static HikariDataSource unwrapHikari(DataSource ds) {
        if (ds instanceof HikariDataSource hikari) {
            return hikari;
        }
        try {
            if (ds.isWrapperFor(HikariDataSource.class)) {
                return ds.unwrap(HikariDataSource.class);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("AUOYOO_GUARD_L2 unwrap DataSource ไม่ได้: " + ds.getClass().getName(), e);
        }
        throw new IllegalStateException("AUOYOO_GUARD_L2 DataSource ไม่ใช่ HikariDataSource: " + ds.getClass().getName());
    }
}
