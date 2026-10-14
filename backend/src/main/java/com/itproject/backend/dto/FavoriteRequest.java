package com.itproject.backend.dto;

import jakarta.validation.constraints.NotNull;

import java.time.Instant;

public class FavoriteRequest {

    @NotNull
    private Integer productId;

    /**
     * ไม่บังคับ — "เลิกทำ" หลังลบจากหน้ารายการโปรด ส่งเวลาบันทึกเดิมกลับมา รายการจึงกลับไปอยู่ที่เดิม
     * รับเฉพาะเวลาในอดีต (อนาคต/ไม่ส่ง = ตอนนี้)
     */
    private Instant savedAt;

    public Integer getProductId() { return productId; }
    public void setProductId(Integer productId) { this.productId = productId; }
    public Instant getSavedAt() { return savedAt; }
    public void setSavedAt(Instant savedAt) { this.savedAt = savedAt; }
}
