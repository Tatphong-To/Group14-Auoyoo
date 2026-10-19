package com.itproject.backend.testsupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** L1 allow-list — ไม่เชื่อมต่ออะไรเลย (ฟังก์ชันล้วน) */
class TestDatabaseUrlValidatorTest {

    private static final String USER = TestDatabaseGuard.USERNAME;

    @Test
    void acceptsOnlyTheCanonicalTestDatabase() {
        assertThat(TestDatabaseGuard.validate(TestDatabaseGuard.JDBC_URL, USER, "5433", "it_project_db")).isEmpty();
        assertThat(TestDatabaseGuard.validate(TestDatabaseGuard.JDBC_URL, USER, null, null)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "jdbc:postgresql://127.0.0.1:5432/auoyoo_test",              // Windows service / default ของ application.properties หลัก
            "jdbc:postgresql://localhost:55432/auoyoo_test",             // พึ่ง DNS/hosts
            "jdbc:postgresql://[::1]:55432/auoyoo_test",                 // IPv6
            "jdbc:postgresql://127.0.0.2:55432/auoyoo_test",             // loopback อื่น (Windows route ทั้ง 127/8)
            "jdbc:postgresql://127.0.0.1:55432,127.0.0.1:5432/auoyoo_test", // หลาย host
            "jdbc:postgresql://127.0.0.1/auoyoo_test",                   // ไม่ระบุ port (= 5432)
            "jdbc:postgresql://127.0.0.1:55432/foo_test",                // ชื่อลงท้าย _test แต่ไม่ใช่ test DB
            "jdbc:postgresql://127.0.0.1:55432/it_project_db",
            "jdbc:postgresql://127.0.0.1:55432/auoyoo_test?socketFactory=javax.net.SocketFactory",
            "jdbc:postgresql://127.0.0.1:55432/auoyoo_test?service=dev",
            "jdbc:postgresql://127.0.0.1:55432/auoyoo_test?localSocketAddress=127.0.0.1",
            "jdbc:postgresql://127.0.0.1:55432/auoyoo_test?ApplicationName=auoyoo-test",
            "jdbc:postgresql:auoyoo_test",
            "jdbc:h2:mem:auoyoo_test",
            " jdbc:postgresql://127.0.0.1:55432/auoyoo_test"
    })
    void rejectsEverythingElse(String url) {
        assertThat(TestDatabaseGuard.validate(url, USER, null, null)).isNotEmpty();
    }

    @Test
    void rejectsMissingUrlAndWrongUser() {
        assertThat(TestDatabaseGuard.validate(null, USER, null, null)).isNotEmpty();
        assertThat(TestDatabaseGuard.validate("", USER, null, null)).isNotEmpty();
        assertThat(TestDatabaseGuard.validate(TestDatabaseGuard.JDBC_URL, "postgres", null, null)).isNotEmpty();
        assertThat(TestDatabaseGuard.validate(TestDatabaseGuard.JDBC_URL, null, null, null)).isNotEmpty();
    }

    @Test
    void rejectsWhenDevDatabaseCollidesWithTestDatabase() {
        assertThat(TestDatabaseGuard.validate(TestDatabaseGuard.JDBC_URL, USER, "55432", null)).isNotEmpty();
        assertThat(TestDatabaseGuard.validate(TestDatabaseGuard.JDBC_URL, USER, null, "auoyoo_test")).isNotEmpty();
    }

    @Test
    void problemMessagesNeverEchoTheConfiguredUrl() {
        String secretLooking = "jdbc:postgresql://db.internal.example:6543/prod_db?password=hunter2";
        assertThat(String.join(" ", TestDatabaseGuard.validate(secretLooking, USER, null, null)))
                .doesNotContain("db.internal.example", "6543", "prod_db", "hunter2");
    }
}
