package com.itproject.backend.testsupport;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** L3 SQL + ความสอดคล้องของค่าระหว่างโค้ด / test config / ไฟล์ของ test DB — ไม่เชื่อมต่อ DB */
class GuardSqlTest {

    private static final Path TEST_DB = Path.of("..", "database", "test");

    @Test
    void guardSqlChecksEveryIdentityAndHasNoResultSetToPassWithZeroRows() {
        String sql = GuardSql.forTestDatabase();
        assertThat(sql).startsWith("DO $auoyoo_guard$")
                .contains("current_database() IS DISTINCT FROM 'auoyoo_test'")
                .contains("current_setting('cluster_name', true) IS DISTINCT FROM 'auoyoo-test'")
                .contains("current_user IS DISTINCT FROM 'auoyoo_test'")
                .contains("rolname = current_user", "rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls")
                .contains("to_regclass('public.auoyoo_test_marker') IS NULL")
                .contains("token = '" + TestDatabaseGuard.MARKER_TOKEN + "'")
                .contains("seed_mode = 'seeded'")
                .contains(GuardSql.WRONG_DATABASE, GuardSql.WRONG_CLUSTER, GuardSql.WRONG_USER, GuardSql.PRIVILEGED_USER,
                        GuardSql.MARKER_MISSING, GuardSql.TOKEN_MISMATCH, GuardSql.NOT_SEEDED)
                .doesNotContainIgnoringCase("SELECT 1/");
    }

    @Test
    void buildRejectsValuesThatCouldBreakOutOfTheSqlLiteral() {
        assertThatThrownBy(() -> GuardSql.build("auoyoo_test' OR '1'='1", "c", "u", "t")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GuardSql.build("d", "c", "u", null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> GuardSql.build("d", "c$$", "u", "t")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void markerTokenMatchesTheInitScripts() throws Exception {
        assertThat(Files.readString(TEST_DB.resolve("init/90-marker.sql"), StandardCharsets.UTF_8)).contains(TestDatabaseGuard.MARKER_TOKEN);
        assertThat(Files.readString(TEST_DB.resolve("init/60-decoys.sql"), StandardCharsets.UTF_8)).contains(TestDatabaseGuard.MARKER_TOKEN);
    }

    @Test
    void testConfigAndComposePointAtTheSameIsolatedDatabase() throws Exception {
        Properties config = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("config/application.properties")) {
            assertThat(in).isNotNull();
            config.load(in);
        }
        assertThat(config.getProperty("spring.datasource.url")).isEqualTo(TestDatabaseGuard.JDBC_URL);
        assertThat(config.getProperty("spring.datasource.username")).isEqualTo(TestDatabaseGuard.USERNAME);
        assertThat(config.getProperty("spring.mail.host")).isEqualTo("127.0.0.1");
        assertThat(config.getProperty("app.cloudinary.url")).isEmpty();

        String compose = Files.readString(TEST_DB.resolve("docker-compose.test.yml"), StandardCharsets.UTF_8);
        assertThat(compose)
                .contains("name: auoyoo-test", "container_name: itproject_test_db", "cluster_name=" + TestDatabaseGuard.CLUSTER_NAME,
                        "published: \"" + TestDatabaseGuard.PORT + "\"", "host_ip: 127.0.0.1", "type: tmpfs",
                        "POSTGRES_DB: " + TestDatabaseGuard.DATABASE,
                        "create_host_path: false", "${AUOYOO_SEED_DIR:?")
                .doesNotContain("pgdata18", "itproject_db\n", "restart: always",
                        // superuser ของ init ต้องไม่ใช่ user ของแอป และไม่ใช้รหัสผ่านเดียวกัน
                        "POSTGRES_USER: " + TestDatabaseGuard.USERNAME + "\n", "POSTGRES_USER: " + TestDatabaseGuard.USERNAME + "\r",
                        "POSTGRES_PASSWORD: " + config.getProperty("spring.datasource.password"));
    }

    @Test
    void appUserIsANonPrivilegedRoleCreatedByInit_withOnlyDmlGrants() throws Exception {
        Properties config = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("config/application.properties")) {
            assertThat(in).isNotNull();
            config.load(in);
        }
        String role = Files.readString(TEST_DB.resolve("init/05-app-role.sql"), StandardCharsets.UTF_8);
        assertThat(role).contains("CREATE ROLE " + TestDatabaseGuard.USERNAME + " LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS PASSWORD '"
                + config.getProperty("spring.datasource.password") + "'");

        String grants = Files.readString(TEST_DB.resolve("init/45-app-grants.sql"), StandardCharsets.UTF_8);
        assertThat(grants)
                .contains("GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO " + TestDatabaseGuard.USERNAME)
                .contains("GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO " + TestDatabaseGuard.USERNAME)
                .contains("AUOYOO_INIT app role must be a non-privileged login role")
                .doesNotContainIgnoringCase("GRANT ALL")
                .doesNotContainPattern("(?i)GRANT[^;]*(TRUNCATE|CREATE|SUPERUSER)");
    }

    @Test
    void driverConfigMakesTheGuardFactoryTheDefaultForEveryPgjdbcConnection() throws Exception {
        Properties driverConfig = new Properties();
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("org/postgresql/driverconfig.properties")) {
            assertThat(in).isNotNull();
            driverConfig.load(in);
        }
        assertThat(driverConfig.getProperty("socketFactory")).isEqualTo(GuardSocketFactory.class.getName());
        assertThat(driverConfig.getProperty("socketFactoryArg")).isNull(); // ไม่มี token = ปฏิเสธทุกปลายทาง
    }
}
