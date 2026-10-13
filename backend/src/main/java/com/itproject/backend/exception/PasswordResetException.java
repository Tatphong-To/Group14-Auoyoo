package com.itproject.backend.exception;

import org.springframework.http.HttpStatus;

/**
 * error ของ flow รีเซ็ตรหัสผ่านที่ frontend ต้องแยกกรณีได้ (PasswordResetController ตอบเป็น { code, message, attemptsLeft })
 * code: INVALID_CODE, CODE_EXPIRED, CODE_LOCKED, INVALID_RESET_TOKEN, SAME_PASSWORD
 */
public class PasswordResetException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Integer attemptsLeft;

    public PasswordResetException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public PasswordResetException(HttpStatus status, String code, String message, Integer attemptsLeft) {
        super(message);
        this.status = status;
        this.code = code;
        this.attemptsLeft = attemptsLeft;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
    public Integer getAttemptsLeft() { return attemptsLeft; }
}
