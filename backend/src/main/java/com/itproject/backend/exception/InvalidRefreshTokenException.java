package com.itproject.backend.exception;

/** refresh token ไม่มี/ไม่พบ/หมดอายุ/ถูก revoke แล้ว — AuthController ตอบ 401 และลบ cookie ทิ้ง */
public class InvalidRefreshTokenException extends RuntimeException {
    public InvalidRefreshTokenException() {
        super("Refresh token ไม่ถูกต้องหรือหมดอายุ");
    }
}
