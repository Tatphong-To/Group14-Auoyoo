package com.itproject.backend.exception;

import org.springframework.http.HttpStatus;

/**
 * error ของงานบัญชีผู้ใช้ที่ frontend ต้องแยกกรณีได้ — ตอบเป็น { code, message, attemptsLeft? } (GlobalExceptionHandler)
 * รหัสยืนยัน:   INVALID_CODE, CODE_EXPIRED, CODE_LOCKED, INVALID_RESET_TOKEN
 * รหัสผ่าน:      SAME_PASSWORD, WRONG_PASSWORD
 * อีเมล:         SAME_EMAIL, EMAIL_TAKEN, INVALID_ACTION_TOKEN
 * username:    USERNAME_TAKEN
 * รูปโปรไฟล์:    STORAGE_NOT_CONFIGURED, UPLOAD_FAILED
 */
public class AccountException extends RuntimeException {

    private final HttpStatus status;
    private final String code;
    private final Integer attemptsLeft;

    public AccountException(HttpStatus status, String code, String message) {
        this(status, code, message, null);
    }

    public AccountException(HttpStatus status, String code, String message, Integer attemptsLeft) {
        super(message);
        this.status = status;
        this.code = code;
        this.attemptsLeft = attemptsLeft;
    }

    public HttpStatus getStatus() { return status; }
    public String getCode() { return code; }
    public Integer getAttemptsLeft() { return attemptsLeft; }
}
