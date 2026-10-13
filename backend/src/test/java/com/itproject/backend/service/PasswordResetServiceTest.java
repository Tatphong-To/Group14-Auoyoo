package com.itproject.backend.service;

import com.itproject.backend.entity.PasswordResetToken;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.InvalidResetTokenException;
import com.itproject.backend.exception.TooManyRequestsException;
import com.itproject.backend.repository.PasswordResetTokenRepository;
import com.itproject.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Unit test ของ rate-limit / token-invalidation logic ใน PasswordResetService
 * ใช้ mock EmailService/repository ทั้งหมด เพราะเครื่อง dev ไม่มี Gmail credential จริงให้ทดสอบ
 * (ทดสอบ happy path จริงผ่าน curl + DB ไปแล้วแยกต่างหาก โดยแทรก token ตรงผ่าน psql)
 */
@ExtendWith(MockitoExtension.class)
class PasswordResetServiceTest {

    @Mock private UserRepository userRepository;
    @Mock private PasswordResetTokenRepository tokenRepository;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private EmailService emailService;
    @Mock private RefreshTokenService refreshTokenService;

    @Captor private ArgumentCaptor<List<PasswordResetToken>> savedListCaptor;

    private PasswordResetService service;
    private User user;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(userRepository, tokenRepository, passwordEncoder, emailService, refreshTokenService);
        ReflectionTestUtils.setField(service, "frontendUrl", "http://localhost:4200");
        ReflectionTestUtils.setField(service, "rateLimitEnabled", true);

        user = new User();
        user.setId(1L);
        user.setUsername("tester");
        user.setEmail("tester@example.com");
    }

    @Test
    void requestReset_emailNotFound_returnsGenericMessageAndNeverCallsEmailService() {
        when(userRepository.findByEmail("nobody@example.com")).thenReturn(Optional.empty());

        String message = service.requestReset("nobody@example.com");

        assertThat(message).isEqualTo("หากอีเมลนี้มีอยู่ในระบบ ระบบได้ส่งลิงก์รีเซ็ตรหัสผ่านไปแล้ว");
        verifyNoInteractions(emailService);
        verify(tokenRepository, never()).save(any());
    }

    @Test
    void requestReset_emailFound_invalidatesOldTokensAndCreatesNewOne() {
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        when(tokenRepository.findByUser_IdAndCreatedAtAfterOrderByCreatedAtDesc(eq(1L), any()))
                .thenReturn(List.of());
        PasswordResetToken oldToken = new PasswordResetToken(user, "old-token", LocalDateTime.now().plusMinutes(10));
        when(tokenRepository.findByUser_IdAndUsedFalse(1L)).thenReturn(List.of(oldToken));

        String message = service.requestReset("tester@example.com");

        assertThat(message).isEqualTo("หากอีเมลนี้มีอยู่ในระบบ ระบบได้ส่งลิงก์รีเซ็ตรหัสผ่านไปแล้ว");
        assertThat(oldToken.isUsed()).isTrue(); // token เก่าถูกทำให้หมดสิทธิ์
        verify(tokenRepository).saveAll(savedListCaptor.capture());
        assertThat(savedListCaptor.getValue()).containsExactly(oldToken);

        ArgumentCaptor<PasswordResetToken> newTokenCaptor = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(newTokenCaptor.capture());
        assertThat(newTokenCaptor.getValue().getUser()).isEqualTo(user);
        assertThat(newTokenCaptor.getValue().isUsed()).isFalse();

        ArgumentCaptor<String> linkCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendPasswordResetEmail(eq("tester@example.com"), linkCaptor.capture());
        assertThat(linkCaptor.getValue()).startsWith("http://localhost:4200/reset-password?token=");
    }

    @Test
    void requestReset_emailSendFails_exceptionPropagates() {
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        when(tokenRepository.findByUser_IdAndCreatedAtAfterOrderByCreatedAtDesc(eq(1L), any()))
                .thenReturn(List.of());
        when(tokenRepository.findByUser_IdAndUsedFalse(1L)).thenReturn(List.of());
        doThrow(new IllegalStateException("smtp down")).when(emailService)
                .sendPasswordResetEmail(anyString(), anyString());

        assertThatThrownBy(() -> service.requestReset("tester@example.com"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void requestReset_secondCallWithinCooldown_throwsTooManyRequests() {
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        PasswordResetToken justRequested = new PasswordResetToken(user, "recent", LocalDateTime.now().plusMinutes(15));
        ReflectionTestUtils.setField(justRequested, "createdAt", LocalDateTime.now().minusSeconds(10)); // 10s ago < 60s cooldown
        when(tokenRepository.findByUser_IdAndCreatedAtAfterOrderByCreatedAtDesc(eq(1L), any()))
                .thenReturn(List.of(justRequested));

        assertThatThrownBy(() -> service.requestReset("tester@example.com"))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("วินาที");

        verifyNoInteractions(emailService);
        verify(tokenRepository, never()).findByUser_IdAndUsedFalse(anyLong());
    }

    @Test
    void requestReset_fourthRequestWithinWindow_throwsTooManyRequests() {
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        List<PasswordResetToken> threeRecent = List.of(
                tokenAt(120), tokenAt(300), tokenAt(600) // ทั้งหมดเกิน cooldown 60s แล้ว แต่ครบโควต้า 3 ครั้ง/15 นาที
        );
        when(tokenRepository.findByUser_IdAndCreatedAtAfterOrderByCreatedAtDesc(eq(1L), any()))
                .thenReturn(threeRecent);

        assertThatThrownBy(() -> service.requestReset("tester@example.com"))
                .isInstanceOf(TooManyRequestsException.class)
                .hasMessageContaining("บ่อยเกินไป");
    }

    @Test
    void requestReset_rateLimitDisabled_skipsCheckEvenWhenOverQuota() {
        ReflectionTestUtils.setField(service, "rateLimitEnabled", false);
        when(userRepository.findByEmail("tester@example.com")).thenReturn(Optional.of(user));
        when(tokenRepository.findByUser_IdAndUsedFalse(1L)).thenReturn(List.of());

        service.requestReset("tester@example.com");

        verify(tokenRepository, never()).findByUser_IdAndCreatedAtAfterOrderByCreatedAtDesc(anyLong(), any());
        verify(emailService).sendPasswordResetEmail(anyString(), anyString());
    }

    @Test
    void resetPassword_validToken_encodesPasswordAndMarksTokenUsed() {
        PasswordResetToken token = new PasswordResetToken(user, "good-token", LocalDateTime.now().plusMinutes(5));
        when(tokenRepository.findByToken("good-token")).thenReturn(Optional.of(token));
        when(passwordEncoder.encode("NewPass123!")).thenReturn("hashed-value");

        service.resetPassword("good-token", "NewPass123!");

        assertThat(user.getPassword()).isEqualTo("hashed-value");
        assertThat(token.isUsed()).isTrue();
        verify(userRepository).save(user);
        verify(tokenRepository).save(token);
        verify(refreshTokenService).revokeAllForUser(1L); // ทุกเครื่องที่ Remember me ไว้ต้อง login ใหม่
    }

    @Test
    void resetPassword_tokenNotFound_throwsInvalidResetToken() {
        when(tokenRepository.findByToken("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resetPassword("missing", "NewPass123!"))
                .isInstanceOf(InvalidResetTokenException.class)
                .hasMessage("ลิงก์รีเซ็ตรหัสผ่านไม่ถูกต้องหรือหมดอายุ");
    }

    @Test
    void resetPassword_tokenAlreadyUsed_throwsInvalidResetToken() {
        PasswordResetToken token = new PasswordResetToken(user, "used-token", LocalDateTime.now().plusMinutes(5));
        token.setUsed(true);
        when(tokenRepository.findByToken("used-token")).thenReturn(Optional.of(token));

        assertThatThrownBy(() -> service.resetPassword("used-token", "NewPass123!"))
                .isInstanceOf(InvalidResetTokenException.class);
        verify(userRepository, never()).save(any());
    }

    @Test
    void resetPassword_tokenExpired_throwsInvalidResetToken() {
        PasswordResetToken token = new PasswordResetToken(user, "expired-token", LocalDateTime.now().minusMinutes(1));
        when(tokenRepository.findByToken("expired-token")).thenReturn(Optional.of(token));

        assertThatThrownBy(() -> service.resetPassword("expired-token", "NewPass123!"))
                .isInstanceOf(InvalidResetTokenException.class);
        verify(userRepository, never()).save(any());
    }

    private PasswordResetToken tokenAt(int secondsAgo) {
        PasswordResetToken t = new PasswordResetToken(user, "t-" + secondsAgo, LocalDateTime.now().plusMinutes(15));
        ReflectionTestUtils.setField(t, "createdAt", LocalDateTime.now().minusSeconds(secondsAgo));
        return t;
    }
}
