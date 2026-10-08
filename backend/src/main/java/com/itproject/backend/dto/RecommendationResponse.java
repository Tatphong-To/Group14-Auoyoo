package com.itproject.backend.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class RecommendationResponse {
    private boolean understood;
    private String reason;
    private String message;
    private String narration;
    private List<ProductResponse> products;
    // เงื่อนไขที่ใช้ค้นจริง ให้หน้าแชทส่งกลับมาเป็น context ของข้อความถัดไป — null เมื่อไม่ได้ค้น (ถามกลับ / ไม่เข้าใจ / โหมด auto)
    private RecommendationCriteria criteria;

    public RecommendationResponse(boolean understood, String reason, String message, String narration,
                                  List<ProductResponse> products) {
        this(understood, reason, message, narration, products, null);
    }
}
