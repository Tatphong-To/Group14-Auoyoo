package com.itproject.backend.exception;

/** 400 — input ของ /api/recommend/* เกินขนาดที่กำหนด (ข้อความยาวเกิน, ids เยอะเกิน) */
public class InvalidRecommendationRequestException extends RuntimeException {
    public InvalidRecommendationRequestException(String message) {
        super(message);
    }
}
