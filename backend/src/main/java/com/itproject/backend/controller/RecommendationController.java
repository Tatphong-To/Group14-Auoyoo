package com.itproject.backend.controller;

import com.itproject.backend.dto.CompareExplanationResponse;
import com.itproject.backend.dto.RecommendationQueryRequest;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.service.RecommendationService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * ฟีเจอร์ AI แนะนำสินค้า — backend เลือกสินค้าจริงจาก DB ก่อนเสมอ แล้วให้ LLM เรียบเรียงคำอธิบายเท่านั้น (ดู RecommendationService)
 */
@RestController
@RequestMapping("/api/recommend")
public class RecommendationController {

    private final RecommendationService recommendationService;

    public RecommendationController(RecommendationService recommendationService) {
        this.recommendationService = recommendationService;
    }

    @PostMapping("/query")
    public RecommendationResponse query(@Valid @RequestBody RecommendationQueryRequest request) {
        return recommendationService.query(request.getMessage());
    }

    @GetMapping("/auto")
    public RecommendationResponse auto() {
        return recommendationService.auto();
    }

    @GetMapping("/compare-explain")
    public CompareExplanationResponse compareExplain(@RequestParam List<Integer> ids) {
        return recommendationService.compareExplain(ids);
    }
}
