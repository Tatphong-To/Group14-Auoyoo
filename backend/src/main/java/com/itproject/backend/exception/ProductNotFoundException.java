package com.itproject.backend.exception;

public class ProductNotFoundException extends RuntimeException {
    public ProductNotFoundException(Integer id) {
        super("Product not found: " + id);
    }

    /** ใช้เมื่อต้องการข้อความที่แสดงให้ผู้ใช้เห็นตรง ๆ (เช่น ภาษาไทยของ /api/recommend/compare-explain) */
    public ProductNotFoundException(String message) {
        super(message);
    }
}