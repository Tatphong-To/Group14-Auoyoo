package com.itproject.backend.security;

import com.itproject.backend.entity.User;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

/** access token ที่ออกก่อนเปลี่ยนรหัสผ่านล่าสุดใช้ไม่ได้ (เครื่องอื่นหลุดทันที) */
class JwtAuthFilterTest {

    @Test
    void tokensIssuedBeforeThePasswordChange_areRejected() {
        User user = new User();
        LocalDateTime changed = LocalDateTime.of(2026, 10, 14, 12, 0, 30, 500_000_000);
        user.setCredentialsChangedAt(changed);
        Instant changedAt = changed.atZone(ZoneId.systemDefault()).toInstant();

        assertThat(JwtAuthFilter.issuedAfterCredentialsChange(changedAt.minusSeconds(1), user)).isFalse();
        assertThat(JwtAuthFilter.issuedAfterCredentialsChange(changedAt.minusMillis(500), user)).isTrue(); // วินาทีเดียวกัน
        assertThat(JwtAuthFilter.issuedAfterCredentialsChange(changedAt.plusSeconds(1), user)).isTrue();
        assertThat(JwtAuthFilter.issuedAfterCredentialsChange(null, user)).isFalse();
    }

    @Test
    void usersWhoNeverChangedTheirPassword_acceptAnyValidToken() {
        assertThat(JwtAuthFilter.issuedAfterCredentialsChange(Instant.EPOCH, new User())).isTrue();
    }
}
