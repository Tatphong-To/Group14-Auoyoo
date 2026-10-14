package com.itproject.backend.security;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/** เทสต์ทั้งชุดใช้ key ของเทสต์เอง (src/test/resources/config/application.properties) ไม่พึ่ง JWT_SECRET ใน .env */
@SpringBootTest
class JwtSecretTestConfigTest {

    static final String TEST_SECRET = "test-only-jwt-secret-not-for-production-0123456789abcdef";

    @Autowired private Environment environment;
    @Autowired private JwtSecret jwtSecret;

    @Test
    void contextUsesTheTestOnlySecret() {
        assertThat(environment.getProperty("jwt.secret")).isEqualTo(TEST_SECRET);
        assertThat(jwtSecret.bytes()).isEqualTo(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
    }
}
