package com.itproject.backend.exception;

/** สมัครสมาชิกด้วย username/email ที่มีคนใช้แล้ว — AuthController ตอบ 409 พร้อมบอกว่าซ้ำ field ไหน */
public class DuplicateAccountFieldException extends RuntimeException {

    private final String field;

    public DuplicateAccountFieldException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
