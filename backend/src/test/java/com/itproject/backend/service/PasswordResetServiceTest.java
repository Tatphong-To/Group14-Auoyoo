package com.itproject.backend.service;

import com.itproject.backend.config.PasswordResetDevSettings;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.exception.AccountException;
import com.itproject.backend.exception.TooManyRequestsException;
import com.itproject.backend.repository.UserRepository;
import com.itproject.backend.repository.VerificationCodeRepository;
import com.itproject.backend.security.VerificationCodeRateLimiter;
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
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * "ลืมรหัสผ่าน" บนระบบรหัสกลาง (VerificationCodeService ตัวจริง + repository mock)
 * end-to-end ผ่าน HTTP + DB จริงอยู่ใน PasswordResetControllerTest
 */
@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private VerificationCodeRepository codeRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private AccountMailer mailer;
    @Mock private PasswordResetDevSettings devSettings;
    @Mock private RefreshTokenService refreshTokenService;
    @Mock private VerificationCodeRateLimiter rateLimiter;

    private VerificationCodeService codes;
    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        codes = new VerificationCodeService(codeRepository, devSettings, "test-secret");
        service = new PasswordResetService(userRepository, codes, passwordEncoder, mailer, refreshTokenService, rateLimiter);
        user = new User();
        user.setId(1L);
        user.setUsername("tester");
        user.setEmail("tester@example.com");
        user.setPassword("old-hash");
    }

    // ===== ขั้นที่ 1 =====

    @Test
    void requestCode_existingEmail_storesHashOnly_andEmailsSixDigitCode() {
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        when(codeRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        PasswordResetService.CodeRequested result = service.requestCode("tester@example.com");

        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer).sendCode(eq("tester@example.com"), code.capture(), eq(5L), eq(Purpose.PASSWORD_RESET));
        assertThat(code.getValue()).matches("\\d{6}");

        ArgumentCaptor<VerificationCode> saved = ArgumentCaptor.forClass(VerificationCode.class);
        verify(codeRepository).invalidate(eq(1L), anyCollection());
        verify(codeRepository).save(saved.capture());
        assertThat(saved.getValue().getPurpose()).isEqualTo(Purpose.PASSWORD_RESET);
        assertThat(saved.getValue().getCodeHash()).isEqualTo(codes.hashCode(1L, code.getValue())).doesNotContain(code.getValue());
        assertThat(result).isEqualTo(new PasswordResetService.CodeRequested(PasswordResetService.SENT_MESSAGE, 300, 60));
    }

    @Test
    void requestCode_unknownEmail_returnsSameResponse_withoutCreatingCodeOrEmail() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        assertThat(service.requestCode("nobody@example.com"))
                .isEqualTo(new PasswordResetService.CodeRequested(PasswordResetService.SENT_MESSAGE, 300, 60));
        verify(rateLimiter).acquire(Purpose.PASSWORD_RESET, "nobody@example.com");
        verifyNoInteractions(codeRepository, mailer);
    }

    @Test
    void requestCode_tooSoon_isRejectedByRateLimiterBeforeTouchingUsers() {
        doThrow(new TooManyRequestsException("กรุณารอ", 42L)).when(rateLimiter).acquire(Purpose.PASSWORD_RESET, "tester@example.com");

        assertThatThrownBy(() -> service.requestCode("tester@example.com")).isInstanceOf(TooManyRequestsException.class);
        verifyNoInteractions(userRepository, codeRepository, mailer);
    }

    // ===== ขั้นที่ 2 =====

    @Test
    void verifyCode_correct_issuesResetTokenStoredAsHash() {
        VerificationCode entity = activeCode("123456");

        PasswordResetService.CodeVerified result = service.verifyCode("tester@example.com", "123456");

        assertThat(result.expiresInSeconds()).isEqualTo(600);
        assertThat(entity.isUsed()).isTrue();
        assertThat(entity.getResetTokenHash()).isEqualTo(VerificationCodeService.sha256(result.resetToken()));
    }

    @Test
    void verifyCode_wrong_reportsAttemptsLeft() {
        VerificationCode entity = activeCode("123456");

        assertThatThrownBy(() -> service.verifyCode("tester@example.com", "000000"))
                .isInstanceOfSatisfying(AccountException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("INVALID_CODE");
                    assertThat(e.getMessage()).isEqualTo("รหัสยืนยันไม่ถูกต้อง");
                    assertThat(e.getAttemptsLeft()).isEqualTo(4);
                });
        assertThat(entity.getAttempts()).isEqualTo(1);
    }

    @Test
    void verifyCode_unknownEmail_looksLikeAWrongCode() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.verifyCode("nobody@example.com", "123456"))
                .hasFieldOrPropertyWithValue("code", "INVALID_CODE");
    }

    // ===== ขั้นที่ 3 =====

    @Test
    void resetPassword_validToken_updatesPassword_logsOutEverywhere() {
        VerificationCode entity = verifiedCode("reset-token", Purpose.PASSWORD_RESET);
        when(passwordEncoder.matches("NewPass123!", "old-hash")).thenReturn(false);
        when(passwordEncoder.encode("NewPass123!")).thenReturn("new-hash");

        assertThat(service.resetPassword("reset-token", "NewPass123!")).isEqualTo("tester");

        assertThat(user.getPassword()).isEqualTo("new-hash");
        assertThat(user.getCredentialsChangedAt()).isNotNull(); // access token เดิมทุกเครื่องใช้ไม่ได้
        assertThat(entity.isResetTokenUsed()).isTrue();
        verify(refreshTokenService).revokeAllForUser(1L);
    }

    @Test
    void resetPassword_sameAsOldPassword_isRejected_withoutBurningToken() {
        VerificationCode entity = verifiedCode("reset-token", Purpose.PASSWORD_RESET);
        when(passwordEncoder.matches("OldPass123!", "old-hash")).thenReturn(true);

        assertThatThrownBy(() -> service.resetPassword("reset-token", "OldPass123!"))
                .hasFieldOrPropertyWithValue("code", "SAME_PASSWORD");
        assertThat(entity.isResetTokenUsed()).isFalse();
    }

    @Test
    void resetPassword_tokenUsedOrExpiredOrUnknown_isRejected() {
        VerificationCode used = verifiedCode("used", Purpose.PASSWORD_RESET);
        used.setResetTokenUsed(true);
        VerificationCode expired = verifiedCode("expired", Purpose.PASSWORD_RESET);
        expired.setResetTokenExpiresAt(LocalDateTime.now().minusSeconds(1));
        when(codeRepository.findByResetTokenHash(VerificationCodeService.sha256("made-up"))).thenReturn(Optional.empty());

        for (String token : new String[]{"used", "expired", "made-up"}) {
            assertThatThrownBy(() -> service.resetPassword(token, "NewPass123!"))
                    .withFailMessage(token).hasFieldOrPropertyWithValue("code", "INVALID_RESET_TOKEN");
        }
        verify(refreshTokenService, never()).revokeAllForUser(any());
    }

    @Test
    void resetPassword_withAPasswordChangeToken_isRejected() {
        verifiedCode("change-token", Purpose.PASSWORD_CHANGE);
        assertThatThrownBy(() -> service.resetPassword("change-token", "NewPass123!"))
                .hasFieldOrPropertyWithValue("code", "INVALID_RESET_TOKEN");
    }

    private VerificationCode activeCode(String code) {
        VerificationCode entity = new VerificationCode(user, Purpose.PASSWORD_RESET, null, codes.hashCode(1L, code),
                LocalDateTime.now().plusMinutes(5));
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        when(codeRepository.findFirstByUser_IdAndPurposeOrderByCreatedAtDescIdDesc(1L, Purpose.PASSWORD_RESET))
                .thenReturn(Optional.of(entity));
        lenient().when(codeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        return entity;
    }

    private VerificationCode verifiedCode(String token, Purpose purpose) {
        VerificationCode entity = new VerificationCode(user, purpose, null, "irrelevant", LocalDateTime.now().minusMinutes(1));
        entity.setUsed(true);
        entity.setResetTokenHash(VerificationCodeService.sha256(token));
        entity.setResetTokenExpiresAt(LocalDateTime.now().plusMinutes(10));
        lenient().when(codeRepository.findByResetTokenHash(VerificationCodeService.sha256(token))).thenReturn(Optional.of(entity));
        lenient().when(codeRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        return entity;
    }
}
