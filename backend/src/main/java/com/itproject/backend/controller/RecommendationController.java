package com.itproject.backend.controller;

import com.itproject.backend.dto.CompareExplanationResponse;
import com.itproject.backend.dto.RecommendationQueryRequest;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.exception.InvalidRecommendationRequestException;
import com.itproject.backend.service.RecommendationService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

/**
 * ฟีเจอร์ AI แนะนำสินค้า — backend เลือกสินค้าจริงจาก DB ก่อนเสมอ แล้วให้ LLM เรียบเรียงคำอธิบายเท่านั้น (ดู RecommendationService)
 * จำกัดขนาด input ที่นี่ ส่วนจำนวนครั้งต่อชั่วโมงอยู่ที่ RecommendRateLimitInterceptor
 */
@RestController
@RequestMapping("/api/recommend")
public class RecommendationController {

    private final RecommendationService recommendationService;
    private final int maxMessageLength;
    private final int maxCompareIds;

    public RecommendationController(RecommendationService recommendationService,
                                    @Value("${app.recommend.max-message-length}") int maxMessageLength,
                                    @Value("${app.recommend.max-compare-ids}") int maxCompareIds) {
        this.recommendationService = recommendationService;
        this.maxMessageLength = maxMessageLength;
        this.maxCompareIds = maxCompareIds;
    }

    @PostMapping("/query")
    public RecommendationResponse query(@Valid @RequestBody RecommendationQueryRequest request) {
        String message = request.getMessage();
        if (message.codePointCount(0, message.length()) > maxMessageLength) {
            throw new InvalidRecommendationRequestException("ข้อความยาวเกินไป พิมพ์ได้ไม่เกิน " + maxMessageLength + " ตัวอักษร");
        }
        return recommendationService.query(message, request.getContext());
    }

    @GetMapping("/auto")
    public RecommendationResponse auto() {
        return recommendationService.auto();
    }

    @GetMapping("/compare-explain")
    public CompareExplanationResponse compareExplain(@RequestParam("ids") List<Integer> requestedIds) {
        // ตัด id ซ้ำก่อน (คงลำดับเดิม) แล้วค่อยนับเพดาน — "2,2,2" คือสินค้าชิ้นเดียว
        List<Integer> ids = requestedIds.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            throw new InvalidRecommendationRequestException("กรุณาเลือกสินค้าที่ต้องการเปรียบเทียบ");
        }
        if (ids.size() > maxCompareIds) {
            throw new InvalidRecommendationRequestException("เปรียบเทียบได้สูงสุด " + maxCompareIds + " ชิ้น");
        }
        return recommendationService.compareExplain(ids);
    }
}
