package com.itproject.backend.service;

import com.itproject.backend.entity.VerificationCode.Purpose;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AccountMailerTest {

    @Test
    void sendFailure_isLoggedNotThrown() {
        EmailService emailService = mock(EmailService.class);
        doThrow(new IllegalStateException("smtp down")).when(emailService)
                .sendVerificationCode("a@example.com", "123456", 5, Purpose.PASSWORD_RESET);

        assertThatCode(() -> new AccountMailer(emailService).sendCode("a@example.com", "123456", 5, Purpose.PASSWORD_RESET))
                .doesNotThrowAnyException();
        verify(emailService).sendVerificationCode("a@example.com", "123456", 5, Purpose.PASSWORD_RESET);
    }

    @Test
    void emailChangedNoticeFailure_isLoggedNotThrown() {
        EmailService emailService = mock(EmailService.class);
        doThrow(new IllegalStateException("smtp down")).when(emailService).sendEmailChangedNotice("old@example.com", "new@example.com");

        assertThatCode(() -> new AccountMailer(emailService).sendEmailChangedNotice("old@example.com", "new@example.com"))
                .doesNotThrowAnyException();
    }

    @Test
    void maskEmail_hidesMostOfTheLocalPart() {
        org.assertj.core.api.Assertions.assertThat(EmailService.maskEmail("alice@example.com")).isEqualTo("a****@example.com");
    }
}
