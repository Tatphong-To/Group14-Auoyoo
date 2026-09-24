package com.itproject.backend.exception;

/** ไฟล์รูปโปรไฟล์ที่อัปโหลดมาไม่ผ่านเงื่อนไข (ชนิดไฟล์ผิด / ใหญ่เกิน 2 MB / ไฟล์ว่าง) */
public class InvalidFileException extends RuntimeException {
    public InvalidFileException(String message) {
        super(message);
    }
}
