package com.itproject.backend.service;

import com.itproject.backend.config.PasswordResetDevSettings;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.VerificationCode;
import com.itproject.backend.entity.VerificationCode.Purpose;
import com.itproject.backend.repository.VerificationCodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** กฎรหัสยืนยันที่ใช้ร่วมทุกงาน + รหัส/โทเค็นข้ามงานใช้ไม่ได้ */
@ExtendWith(MockitoExtension.class)
class VerificationCodeServiceTest {

    @Mock private VerificationCodeRepository repository;
    @Mock private PasswordResetDevSettings devSettings;

    private VerificationCodeService codes;
    private User user;

    @BeforeEach
    void setUp() {
        codes = new VerificationCodeService(repository, devSettings, "test-secret");
        user = new User();
        user.setId(7L);
        user.setEmail("me@example.com");
        lenient().when(repository.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @Test
    void issue_invalidatesOnlyThatPurpose_andStoresTargetEmail() {
        String code = codes.issue(user, Purpose.EMAIL_CHANGE, "new@example.com");

        assertThat(code).matches("\\d{6}");
        verify(repository).invalidate(7L, List.of(Purpose.EMAIL_CHANGE));
        verify(repository).save(argThat(c -> c.getPurpose() == Purpose.EMAIL_CHANGE
                && "new@example.com".equals(c.getTargetEmail())
                && c.getCodeHash().equals(codes.hashCode(7L, code))));
    }

    @Test
    void verify_looksUpTheLatestCodeOfTheRequestedPurposeOnly() {
        // มีรหัสลืมรหัสผ่านอยู่ แต่ขอยืนยันในงานเปลี่ยนอีเมล -> ไม่เจอรหัสของงานนี้ -> รหัสไม่ถูกต้อง
        when(repository.findFirstByUser_IdAndPurposeOrderByCreatedAtDescIdDesc(7L, Purpose.EMAIL_CHANGE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> codes.verify(user, Purpose.EMAIL_CHANGE, "123456"))
                .hasFieldOrPropertyWithValue("code", "INVALID_CODE");
        verify(repository, never()).findFirstByUser_IdAndPurposeOrderByCreatedAtDescIdDesc(7L, Purpose.PASSWORD_RESET);
    }

    @Test
    void verify_expired_and_locked() {
        VerificationCode entity = code(Purpose.PASSWORD_CHANGE, "123456");
        entity.setExpiresAt(LocalDateTime.now().minusSeconds(1));
        assertThatThrownBy(() -> codes.verify(user, Purpose.PASSWORD_CHANGE, "123456"))
                .hasFieldOrPropertyWithValue("code", "CODE_EXPIRED");

        entity.setExpiresAt(LocalDateTime.now().plusMinutes(5));
        for (int i = 0; i < 4; i++) {
            assertThatThrownBy(() -> codes.verify(user, Purpose.PASSWORD_CHANGE, "000000")).hasFieldOrPropertyWithValue("code", "INVALID_CODE");
        }
        assertThatThrownBy(() -> codes.verify(user, Purpose.PASSWORD_CHANGE, "000000")).hasFieldOrPropertyWithValue("code", "CODE_LOCKED");
        assertThatThrownBy(() -> codes.verify(user, Purpose.PASSWORD_CHANGE, "123456")).hasFieldOrPropertyWithValue("code", "CODE_LOCKED");
    }

    @Test
    void verify_correct_isSingleUse() {
        code(Purpose.EMAIL_CHANGE, "123456");
        codes.verify(user, Purpose.EMAIL_CHANGE, "123456");
        assertThatThrownBy(() -> codes.verify(user, Purpose.EMAIL_CHANGE, "123456")).hasFieldOrPropertyWithValue("code", "INVALID_CODE");
    }

    @Test
    void actionToken_ofOnePurpose_isRejectedByAnother() {
        VerificationCode entity = code(Purpose.PASSWORD_CHANGE, "123456");
        String token = codes.issueActionToken(entity);
        when(repository.findByResetTokenHash(VerificationCodeService.sha256(token))).thenReturn(Optional.of(entity));

        assertThat(codes.findActiveActionToken(Purpose.PASSWORD_CHANGE, token, "x")).isSameAs(entity);
        assertThatThrownBy(() -> codes.findActiveActionToken(Purpose.PASSWORD_RESET, token, "x"))
                .hasFieldOrPropertyWithValue("code", "INVALID_RESET_TOKEN");
    }

    @Test
    void codeHash_differsPerUser_soACodeCannotBeReplayedOnAnotherAccount() {
        assertThat(codes.hashCode(1L, "123456")).isNotEqualTo(codes.hashCode(2L, "123456"));
    }

    private VerificationCode code(Purpose purpose, String raw) {
        VerificationCode entity = new VerificationCode(user, purpose, null, codes.hashCode(7L, raw), LocalDateTime.now().plusMinutes(5));
        lenient().when(repository.findFirstByUser_IdAndPurposeOrderByCreatedAtDescIdDesc(7L, purpose)).thenReturn(Optional.of(entity));
        return entity;
    }
}
