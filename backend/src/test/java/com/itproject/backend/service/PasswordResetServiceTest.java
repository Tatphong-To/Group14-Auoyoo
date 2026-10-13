package com.itproject.backend.service;

import com.itproject.backend.config.PasswordResetDevSettings;
import com.itproject.backend.entity.PasswordResetCode;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.PasswordResetException;
import com.itproject.backend.exception.TooManyRequestsException;
import com.itproject.backend.repository.PasswordResetCodeRepository;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.security.PasswordResetRateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit test ของ flow รหัส 6 หลัก (mock repository/email ทั้งหมด)
 * end-to-end ผ่าน HTTP + DB จริงอยู่ใน PasswordResetControllerTest
 */
@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordResetCodeRepository codeRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private PasswordResetMailer mailer;
    @Mock private PasswordResetDevSettings devSettings;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private PasswordResetRateLimiter rateLimiter;

    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(userRepository, codeRepository, passwordEncoder, mailer,
                refreshTokenService, rateLimiter, devSettings, "test-secret");
        user = new User();
        user.setId(1L);
        user.setUsername("tester");
        user.setEmail("tester@example.com");
        user.setPassword("old-hash");
    }

    // ===== ขั้นที่ 1: ขอรหัส =====

    @Test
    void requestCode_existingEmail_invalidatesOldCodes_storesHashOnly_andEmailsSixDigitCode() {
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));

        PasswordResetService.CodeRequested result = service.requestCode("tester@example.com");

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendCode(eq("tester@example.com"), code.capture(), eq(5L));
        assertThat(code.getValue()).matches("\\d{6}");

        ArgumentCaptor<PasswordResetCode> saved = ArgumentCaptor.forClass(PasswordResetCode.class);
        verify(codeRepository).invalidateAllForUser(1L);
        verify(codeRepository).save(saved.capture());
        assertThat(saved.getValue().getCodeHash())
                .isEqualTo(service.hashCode(1L, code.getValue()))
                .doesNotContain(code.getValue());
        assertThat(saved.getValue().getExpiresAt()).isBetween(LocalDateTime.now().plusMinutes(4), LocalDateTime.now().plusMinutes(5));

        assertThat(result.message()).isEqualTo(PasswordResetService.SENT_MESSAGE);
        assertThat(result.expiresInSeconds()).isEqualTo(300);
        assertThat(result.resendAfterSeconds()).isEqualTo(60);
    }

    @Test
    void requestCode_unknownEmail_returnsSameResponse_withoutCreatingCodeOrEmail() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        PasswordResetService.CodeRequested result = service.requestCode("nobody@example.com");

        assertThat(result).isEqualTo(new PasswordResetService.CodeRequested(PasswordResetService.SENT_MESSAGE, 300, 60));
        verify(rateLimiter).acquire("nobody@example.com"); // นับ rate limit เหมือนอีเมลที่มีบัญชี
        verifyNoInteractions(codeRepository, mailer);
    }

    @Test
    void requestCode_tooSoon_isRejectedByRateLimiterBeforeTouchingUsers() {
        doThrow(new TooManyRequestsException("กรุณารอ", 42L)).when(rateLimiter).acquire("tester@example.com");

        assertThatThrownBy(() -> service.requestCode("tester@example.com")).isInstanceOf(TooManyRequestsException.class);
        verifyNoInteractions(userRepository, codeRepository, mailer);
    }

    // ===== ขั้นที่ 2: ตรวจรหัส =====

    @Test
    void verifyCode_correct_marksCodeUsed_andIssuesResetTokenStoredAsHash() {
        PasswordResetCode entity = activeCode("123456");

        PasswordResetService.CodeVerified result = service.verifyCode("tester@example.com", "123456");

        assertThat(result.resetToken()).isNotBlank();
        assertThat(result.expiresInSeconds()).isEqualTo(600);
        assertThat(entity.isUsed()).isTrue();
        assertThat(entity.getResetTokenHash()).isEqualTo(PasswordResetService.sha256(result.resetToken()));
        assertThat(entity.getResetTokenExpiresAt()).isAfter(LocalDateTime.now().plusMinutes(9));
    }

    @Test
    void verifyCode_wrong_countsAttempt_andReportsAttemptsLeft() {
        PasswordResetCode entity = activeCode("123456");

        assertThatThrownBy(() -> service.verifyCode("tester@example.com", "000000"))
                .isInstanceOfSatisfying(PasswordResetException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("INVALID_CODE");
                    assertThat(e.getMessage()).isEqualTo("รหัสยืนยันไม่ถูกต้อง");
                    assertThat(e.getAttemptsLeft()).isEqualTo(4);
                });
        assertThat(entity.getAttempts()).isEqualTo(1);
        assertThat(entity.isUsed()).isFalse();
    }

    @Test
    void verifyCode_expired_returnsCodeExpired() {
        PasswordResetCode entity = activeCode("123456");
        entity.setExpiresAt(LocalDateTime.now().minusSeconds(1));

        assertThatThrownBy(() -> service.verifyCode("tester@example.com", "123456"))
                .isInstanceOfSatisfying(PasswordResetException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("CODE_EXPIRED");
                    assertThat(e.getMessage()).isEqualTo("รหัสหมดอายุแล้ว กรุณาขอรหัสใหม่");
                });
    }

    @Test
    void verifyCode_fiveWrongAttempts_locksCode_evenForTheCorrectCodeAfterwards() {
        PasswordResetCode entity = activeCode("123456");

        for (int i = 1; i <= 4; i++) {
            assertThatThrownBy(() -> service.verifyCode("tester@example.com", "000000"))
                    .hasFieldOrPropertyWithValue("code", "INVALID_CODE");
        }
        assertThatThrownBy(() -> service.verifyCode("tester@example.com", "000000"))
                .hasFieldOrPropertyWithValue("code", "CODE_LOCKED");
        assertThat(entity.isUsed()).isTrue();

        assertThatThrownBy(() -> service.verifyCode("tester@example.com", "123456"))
                .hasFieldOrPropertyWithValue("code", "CODE_LOCKED");
    }

    @Test
    void verifyCode_unknownEmail_looksLikeAWrongCode() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.verifyCode("nobody@example.com", "123456"))
                .hasFieldOrPropertyWithValue("code", "INVALID_CODE");
    }

    @Test
    void verifyCode_alreadyVerifiedCode_cannotBeUsedTwice() {
        activeCode("123456");
        service.verifyCode("tester@example.com", "123456");

        assertThatThrownBy(() -> service.verifyCode("tester@example.com", "123456"))
                .hasFieldOrPropertyWithValue("code", "INVALID_CODE");
    }

    // ===== ขั้นที่ 3: ตั้งรหัสผ่านใหม่ =====

    @Test
    void resetPassword_validToken_updatesPassword_burnsToken_andRevokesSessions() {
        PasswordResetCode entity = verifiedCode("reset-token");
        when(passwordEncoder.matches("NewPass123!", "old-hash")).thenReturn(false);
        when(passwordEncoder.encode("NewPass123!")).thenReturn("new-hash");

        String username = service.resetPassword("reset-token", "NewPass123!");

        assertThat(username).isEqualTo("tester");
        assertThat(user.getPassword()).isEqualTo("new-hash");
        assertThat(entity.isResetTokenUsed()).isTrue();
        verify(codeRepository).invalidateAllForUser(1L);
        verify(refreshTokenService).revokeAllForUser(1L);
    }

    @Test
    void resetPassword_sameAsOldPassword_isRejected_withoutBurningToken() {
        PasswordResetCode entity = verifiedCode("reset-token");
        when(passwordEncoder.matches("OldPass123!", "old-hash")).thenReturn(true);

        assertThatThrownBy(() -> service.resetPassword("reset-token", "OldPass123!"))
                .isInstanceOfSatisfying(PasswordResetException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("SAME_PASSWORD");
                    assertThat(e.getMessage()).isEqualTo("รหัสผ่านใหม่ต้องไม่ซ้ำกับรหัสผ่านเดิม");
                });
        assertThat(entity.isResetTokenUsed()).isFalse();
        verify(passwordEncoder, never()).encode(any());
    }

    @Test
    void resetPassword_tokenAlreadyUsed_isRejected() {
        PasswordResetCode entity = verifiedCode("reset-token");
        entity.setResetTokenUsed(true);

        assertThatThrownBy(() -> service.resetPassword("reset-token", "NewPass123!"))
                .hasFieldOrPropertyWithValue("code", "INVALID_RESET_TOKEN");
        verify(refreshTokenService, never()).revokeAllForUser(any());
    }

    @Test
    void resetPassword_tokenExpired_isRejected() {
        PasswordResetCode entity = verifiedCode("reset-token");
        entity.setResetTokenExpiresAt(LocalDateTime.now().minusSeconds(1));

        assertThatThrownBy(() -> service.resetPassword("reset-token", "NewPass123!"))
                .hasFieldOrPropertyWithValue("code", "INVALID_RESET_TOKEN");
    }

    @Test
    void resetPassword_unknownToken_isRejected() {
        when(codeRepository.findByResetTokenHash(anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resetPassword("made-up", "NewPass123!"))
                .hasFieldOrPropertyWithValue("code", "INVALID_RESET_TOKEN");
    }

    private PasswordResetCode activeCode(String code) {
        PasswordResetCode entity = new PasswordResetCode(user, service.hashCode(1L, code), LocalDateTime.now().plusMinutes(5));
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        when(codeRepository.findFirstByUser_IdOrderByCreatedAtDescIdDesc(1L)).thenReturn(Optional.of(entity));
        return entity;
    }

    private PasswordResetCode verifiedCode(String resetToken) {
        PasswordResetCode entity = new PasswordResetCode(user, "irrelevant", LocalDateTime.now().minusMinutes(1));
        entity.setUsed(true);
        entity.setResetTokenHash(PasswordResetService.sha256(resetToken));
        entity.setResetTokenExpiresAt(LocalDateTime.now().plusMinutes(10));
        when(codeRepository.findByResetTokenHash(PasswordResetService.sha256(resetToken))).thenReturn(Optional.of(entity));
        return entity;
    }
}
