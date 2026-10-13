package com.itproject.backend.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class PasswordResetMailerTest {

    @Test
    void sendFailure_isLoggedNotThrown() {
        EmailService emailService = mock(EmailService.class);
        doThrow(new IllegalStateException("smtp down")).when(emailService).sendPasswordResetCode("a@example.com", "123456", 5);

        assertThatCode(() -> new PasswordResetMailer(emailService).sendCode("a@example.com", "123456", 5))
                .doesNotThrowAnyException();
        verify(emailService).sendPasswordResetCode("a@example.com", "123456", 5);
    }
}
