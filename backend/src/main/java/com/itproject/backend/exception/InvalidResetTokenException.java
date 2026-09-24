package com.itproject.backend.exception;

/** Token ไม่มีอยู่จริง / ถูกใช้ไปแล้ว / หมดอายุ — ตอบข้อความเดียวกันทั้ง 3 กรณี ไม่บอกรายละเอียดว่าเป็นกรณีไหน */
public class InvalidResetTokenException extends RuntimeException {
    public InvalidResetTokenException() {
        super("ลิงก์รีเซ็ตรหัสผ่านไม่ถูกต้องหรือหมดอายุ");
    }
}
