package com.itproject.backend.exception;

/** Rate limit ของ /api/auth/forgot-password โดนชน (ดู PasswordResetService.checkRateLimit) */
public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException(String message) {
        super(message);
    }
}
