package com.itproject.backend.testsupport;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.pool.HikariPool;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 2D เท่านั้น — ต้องมี test DB แยก (scripts/test-db.ps1 -Action up -Mode seeded) ที่ 127.0.0.1:55432
 * Surefire ไม่รันไฟล์ *IT โดยอัตโนมัติ: รันด้วย mvnw test -Dtest=TestDatabaseIdentityIT
 * พิสูจน์ L3: ทุกกรณีที่ไม่ใช่ test DB ต้องล้มด้วย RAISE (SQLSTATE P0001) — ไม่มีกรณีผ่านด้วย 0 แถว
 * ทุก connection ผ่าน L0 (token ที่ลงทะเบียนในเทสต์นี้) จึงไปได้แค่ 127.0.0.1:55432 (container ทดสอบ)
 */
class TestDatabaseIdentityIT {

    private static final String TEST_PASSWORD = "auoyoo_test_only_pw";
    private static final String DECOY_USER = "auoyoo_decoy_user";
    private static final String DECOY_PASSWORD = "auoyoo_decoy_only_pw";
    private static final String DECOY_MARKED = "auoyoo_decoy_marked";
    private static final String DECOY_NO_MARKER = "auoyoo_decoy_nomarker";

    private static HikariConfig config(String database, String user, String password, String initSql) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("identity-it-" + UUID.randomUUID());
        config.setJdbcUrl("jdbc:postgresql://" + TestDatabaseGuard.HOST + ":" + TestDatabaseGuard.PORT + "/" + database);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(1);
        config.setInitializationFailTimeout(1);
        config.setConnectionTimeout(5000);
        config.setConnectionInitSql(initSql);
        config.addDataSourceProperty("socketFactory", GuardSocketFactory.class.getName());
        config.addDataSourceProperty(GuardSocketFactory.TOKEN_PROPERTY, L0Registry.registerNewToken(config.getPoolName()));
        config.addDataSourceProperty("ApplicationName", "auoyoo-test-identity-it");
        return config;
    }

    private static void assertGuardRejects(HikariConfig config, String expectedMessage) {
        assertThatThrownBy(() -> new HikariDataSource(config).close())
                .isInstanceOf(HikariPool.PoolInitializationException.class)
                .satisfies(e -> {
                    SQLException sql = findSqlException(e);
                    assertThat((Throwable) sql).as("SQLException ใน cause").isNotNull();
                    assertThat(sql.getSQLState()).isEqualTo("P0001");
                    assertThat(sql.getMessage()).contains(expectedMessage);
                });
    }

    private static SQLException findSqlException(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof SQLException sql && "P0001".equals(sql.getSQLState())) {
                return sql;
            }
        }
        return null;
    }

    /** L3-T1 + P1: test DB จริงผ่าน และเป็นตัวที่ seed แล้ว */
    @Test
    @Timeout(30)
    void l3t1_testDatabasePasses_andIsTheSeededIsolatedDatabase() throws Exception {
        try (HikariDataSource ds = new HikariDataSource(config(TestDatabaseGuard.DATABASE, TestDatabaseGuard.USERNAME,
                TEST_PASSWORD, GuardSql.forTestDatabase()));
             Connection c = ds.getConnection();
             Statement st = c.createStatement()) {
            assertThat(st.execute(GuardSql.forTestDatabase())).as("DO block ไม่มี result set").isFalse();
            try (ResultSet rs = st.executeQuery("SELECT current_database(), current_setting('cluster_name'), "
                    + "(SELECT seed_mode FROM public.auoyoo_test_marker), (SELECT count(*) FROM public.products)")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo(TestDatabaseGuard.DATABASE);
                assertThat(rs.getString(2)).isEqualTo(TestDatabaseGuard.CLUSTER_NAME);
                assertThat(rs.getString(3)).isEqualTo("seeded");
                assertThat(rs.getLong(4)).isPositive();
            }
        }
    }

    /** L3-T2: DB ผิดชื่อแม้มี marker + token ถูก */
    @Test
    @Timeout(30)
    void l3t2_wrongDatabaseIsRejectedEvenWithAValidMarker() {
        assertGuardRejects(config(DECOY_MARKED, TestDatabaseGuard.USERNAME, TEST_PASSWORD, GuardSql.forTestDatabase()),
                GuardSql.WRONG_DATABASE);
    }

    /** L3-T3: cluster_name ไม่ตรง (จำลองด้วยค่าที่คาดหวังต่างไป — cluster_name ตั้งระดับ server) */
    @Test
    @Timeout(30)
    void l3t3_wrongClusterIsRejected() {
        assertGuardRejects(config(TestDatabaseGuard.DATABASE, TestDatabaseGuard.USERNAME, TEST_PASSWORD,
                GuardSql.build(TestDatabaseGuard.DATABASE, "not-auoyoo", TestDatabaseGuard.USERNAME, TestDatabaseGuard.MARKER_TOKEN)),
                GuardSql.WRONG_CLUSTER);
    }

    /** L3-T4: user ผิด */
    @Test
    @Timeout(30)
    void l3t4_wrongUserIsRejected() {
        assertGuardRejects(config(TestDatabaseGuard.DATABASE, DECOY_USER, DECOY_PASSWORD, GuardSql.forTestDatabase()),
                GuardSql.WRONG_USER);
    }

    /** L3-T5: ไม่มีตาราง marker */
    @Test
    @Timeout(30)
    void l3t5_missingMarkerIsRejected() {
        assertGuardRejects(config(DECOY_NO_MARKER, TestDatabaseGuard.USERNAME, TEST_PASSWORD,
                GuardSql.build(DECOY_NO_MARKER, TestDatabaseGuard.CLUSTER_NAME, TestDatabaseGuard.USERNAME, TestDatabaseGuard.MARKER_TOKEN)),
                GuardSql.MARKER_MISSING);
    }

    /** L3-T6: token ไม่ตรง */
    @Test
    @Timeout(30)
    void l3t6_tokenMismatchIsRejected() {
        assertGuardRejects(config(TestDatabaseGuard.DATABASE, TestDatabaseGuard.USERNAME, TEST_PASSWORD,
                GuardSql.build(TestDatabaseGuard.DATABASE, TestDatabaseGuard.CLUSTER_NAME, TestDatabaseGuard.USERNAME, "wrong-token")),
                GuardSql.TOKEN_MISMATCH);
    }

    /** L3-T7: marker ถูกแต่ยังไม่ seed (โหมด empty) */
    @Test
    @Timeout(30)
    void l3t7_unseededDatabaseIsRejected() {
        assertGuardRejects(config(DECOY_MARKED, TestDatabaseGuard.USERNAME, TEST_PASSWORD,
                GuardSql.build(DECOY_MARKED, TestDatabaseGuard.CLUSTER_NAME, TestDatabaseGuard.USERNAME, TestDatabaseGuard.MARKER_TOKEN)),
                GuardSql.NOT_SEEDED);
    }
}
