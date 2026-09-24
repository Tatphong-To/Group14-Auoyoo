package com.itproject.backend.exception;

/**
 * 429 — rate limit โดนชน (ดู PasswordResetService.checkRateLimit, RecommendRateLimitInterceptor)
 * retryAfterSeconds มีค่าเมื่อรู้เวลาที่ต้องรอแน่นอน -> GlobalExceptionHandler ใส่ header Retry-After ให้
 */
public class TooManyRequestsException extends RuntimeException {

    private final Long retryAfterSeconds;

    public TooManyRequestsException(String message) {
        this(message, null);
    }

    public TooManyRequestsException(String message, Long retryAfterSeconds) {
        super(message);
        this.retryAfterSeconds = retryAfterSeconds;
    }

    public Long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
