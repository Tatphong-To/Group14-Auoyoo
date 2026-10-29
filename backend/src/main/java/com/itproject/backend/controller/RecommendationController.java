package com.itproject.backend.controller;

import com.itproject.backend.dto.CompareAnalysisDtos;
import com.itproject.backend.dto.CompareExplanationResponse;
import com.itproject.backend.dto.RecommendationQueryRequest;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.exception.InvalidRecommendationRequestException;
import com.itproject.backend.llm.CompareAnalysisService;
import com.itproject.backend.service.CompareService;
import com.itproject.backend.service.RecommendationService;
import com.itproject.backend.service.UserActivityService;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(RecommendationController.class);

    private final RecommendationService recommendationService;
    private final UserActivityService activityService;
    private final CompareAnalysisService compareAnalysisService;
    private final int maxMessageLength;
    private final int maxCompareIds;

    public RecommendationController(RecommendationService recommendationService,
                                    UserActivityService activityService,
                                    CompareAnalysisService compareAnalysisService,
                                    @Value("${app.recommend.max-message-length}") int maxMessageLength,
                                    @Value("${app.recommend.max-compare-ids}") int maxCompareIds) {
        this.recommendationService = recommendationService;
        this.activityService = activityService;
        this.compareAnalysisService = compareAnalysisService;
        this.maxMessageLength = maxMessageLength;
        this.maxCompareIds = maxCompareIds;
    }

    @PostMapping("/query")
    public RecommendationResponse query(@Valid @RequestBody RecommendationQueryRequest request) {
        String message = request.getMessage();
        if (message.codePointCount(0, message.length()) > maxMessageLength) {
            throw new InvalidRecommendationRequestException("ข้อความยาวเกินไป พิมพ์ได้ไม่เกิน " + maxMessageLength + " ตัวอักษร");
        }
        RecommendationResponse response = recommendationService.query(message, request.getContext());
        // ประวัติการค้นหา + บทสนทนา (หน้า /history) — เฉพาะผู้ที่ล็อกอิน ไม่งั้นข้ามเงียบ ๆ; บันทึกพลาดไม่กระทบคำตอบ
        try {
            activityService.recordAiSearch(message, response, request.getChatId());
        } catch (RuntimeException e) {
            log.warn("record search history failed: {}", e.toString());
        }
        return response;
    }

    /** chatId = รหัสแชทของหน้าเว็บ (ไม่บังคับ) — ผู้ที่ล็อกอินจะถูกเก็บไว้ในบทสนทนาของแชทนั้น */
    @GetMapping("/auto")
    public RecommendationResponse auto(@RequestParam(required = false) String chatId) {
        RecommendationResponse response = recommendationService.auto();
        try {
            activityService.recordAutoRecommend(response, chatId);
        } catch (RuntimeException e) {
            log.warn("record auto recommend history failed: {}", e.toString());
        }
        return response;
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

    /** ผลวิเคราะห์ของ AI หน้าเปรียบเทียบ (JSON ตามโครง ดู CompareAnalysisService) — เก็บผลไว้ต่อชุดสินค้า, refresh = วิเคราะห์ใหม่ */
    @PostMapping("/compare-analysis")
    public CompareAnalysisDtos.Analysis compareAnalysis(@Valid @RequestBody CompareAnalysisDtos.AnalysisRequest request) {
        return compareAnalysisService.analyze(CompareService.normalizeIds(request.ids(), maxCompareIds), request.isRefresh());
    }

    /** ถามเพิ่มเกี่ยวกับสินค้าชุดที่เปรียบเทียบ — ตอบจากข้อมูลสินค้าชุดนั้นเท่านั้น */
    @PostMapping("/compare-ask")
    public CompareAnalysisDtos.AskResponse compareAsk(@Valid @RequestBody CompareAnalysisDtos.AskRequest request) {
        String question = request.question();
        if (question.codePointCount(0, question.length()) > maxMessageLength) {
            throw new InvalidRecommendationRequestException("ข้อความยาวเกินไป พิมพ์ได้ไม่เกิน " + maxMessageLength + " ตัวอักษร");
        }
        return compareAnalysisService.ask(CompareService.normalizeIds(request.ids(), maxCompareIds), question);
    }
}
