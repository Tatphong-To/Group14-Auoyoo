package com.itproject.backend.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecretTest {

    private static final String GOOD = "unit-test-secret-that-is-long-enough-0123456789";

    private static MockEnvironment env(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        return env;
    }

    @Test
    void configuredSecret_isUsedAsIs() {
        assertThat(new JwtSecret(env(), GOOD).bytes()).isEqualTo(GOOD.getBytes(StandardCharsets.UTF_8));
        assertThat(new JwtSecret(env("prod"), "  " + GOOD + "  ").bytes()).isEqualTo(GOOD.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void missingSecret_outsideDev_refusesToStartWithAClearMessage() {
        assertThatThrownBy(() -> new JwtSecret(env(), ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET is not set")
                .hasMessageContaining("openssl rand -base64 64");
        assertThatThrownBy(() -> new JwtSecret(env("prod"), null)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new JwtSecret(env("prod"), "   ")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void missingSecret_inDev_generatesARandomKeyPerStart() {
        byte[] first = new JwtSecret(env("dev"), "").bytes();
        byte[] second = new JwtSecret(env("dev"), "").bytes();
        assertThat(first.length).isGreaterThanOrEqualTo(JwtSecret.MIN_BYTES);
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void tooShortSecret_isRejectedInEveryProfile() {
        String shortSecret = "x".repeat(JwtSecret.MIN_BYTES - 1);
        assertThatThrownBy(() -> new JwtSecret(env(), shortSecret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("too short").hasMessageContaining("31 bytes");
        assertThatThrownBy(() -> new JwtSecret(env("dev"), shortSecret)).isInstanceOf(IllegalStateException.class);
        assertThat(new JwtSecret(env(), "x".repeat(JwtSecret.MIN_BYTES)).bytes()).hasSize(JwtSecret.MIN_BYTES);
    }

    @Test
    void theOldPublicExampleValue_isRejected() {
        assertThatThrownBy(() -> new JwtSecret(env("dev"), "changeThisToALongRandomSecretKeyAtLeast256BitsForHS256Algorithm"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("old example value");
    }

    @Test
    void tokensSignedWithOneSecret_areRejectedWithAnother() {
        JwtUtil a = new JwtUtil(new JwtSecret(env(), GOOD), 60_000);
        JwtUtil b = new JwtUtil(new JwtSecret(env(), GOOD + "-other"), 60_000);
        String token = a.generateToken(7L, "alice");
        assertThat(a.parseAccessToken(token)).get().extracting(JwtUtil.AccessClaims::userId).isEqualTo(7L);
        assertThat(b.parseAccessToken(token)).isEmpty();
        assertThat(a.parsePurposeToken(a.generatePurposeToken(7L, "x", Duration.ofMinutes(1)), "x")).contains(7L);
    }
}
