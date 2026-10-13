package com.itproject.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

class PasswordResetDevSettingsTest {

    private static MockEnvironment env(String... profiles) {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profiles);
        return environment;
    }

    @Test
    void devProfile_honoursBothSwitches() {
        PasswordResetDevSettings settings = new PasswordResetDevSettings(env("dev"), true, false);
        assertThat(settings.isLogCode()).isTrue();
        assertThat(settings.isRateLimitEnabled()).isFalse();
    }

    @Test
    void noProfile_ignoresBothSwitches_andKeepsSafeDefaults() {
        PasswordResetDevSettings settings = new PasswordResetDevSettings(env(), true, false);
        assertThat(settings.isLogCode()).isFalse();
        assertThat(settings.isRateLimitEnabled()).isTrue();
    }

    @Test
    void otherProfile_suchAsProd_ignoresBothSwitches() {
        PasswordResetDevSettings settings = new PasswordResetDevSettings(env("prod"), true, false);
        assertThat(settings.isLogCode()).isFalse();
        assertThat(settings.isRateLimitEnabled()).isTrue();
    }

    @Test
    void devProfile_withDefaults_staysSafe() {
        PasswordResetDevSettings settings = new PasswordResetDevSettings(env("dev"), false, true);
        assertThat(settings.isLogCode()).isFalse();
        assertThat(settings.isRateLimitEnabled()).isTrue();
    }
}
