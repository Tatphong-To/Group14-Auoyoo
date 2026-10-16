package com.itproject.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** ผลวิเคราะห์ของ AI หน้าเปรียบเทียบสินค้า + ถามเพิ่ม (POST /api/recommend/compare-analysis, /compare-ask) */
public final class CompareAnalysisDtos {

    private CompareAnalysisDtos() {
    }

    /** refresh = กด "วิเคราะห์ใหม่" (ไม่ใช้ผลที่เก็บไว้) — ไม่ส่งมา = false (Boolean: boolean ที่ไม่มีใน JSON ทำให้ 400) */
    public record AnalysisRequest(@NotEmpty List<Integer> ids, Boolean refresh) {
        public boolean isRefresh() {
            return Boolean.TRUE.equals(refresh);
        }
    }

    public record AskRequest(@NotEmpty List<Integer> ids, @NotBlank String question) {
    }

    public record AskResponse(String answer) {
    }

    /**
     * @param sameKind    สินค้าประเภทเดียวกันหรือไม่ — ต่างประเภท = ไม่มีตัวแนะนำ/กรณีเลือก (เทียบกันตรง ๆ ไม่ได้)
     * @param bestValueId สินค้าที่ AI ว่า "คุ้มค่าที่สุด" (null = ไม่ระบุ)
     * @param topSpecId   สินค้าที่ AI ว่า "สเปกสูงสุด" (null = ไม่ระบุ)
     * @param dataAsOf    วันที่ของข้อมูลราคาล่าสุดในชุดนี้ (products.scrape_datetime) — "ข้อมูลสินค้า ณ วันที่ ..."
     * @param cached      ผลนี้มาจากที่เก็บไว้ (ไม่ได้เรียก AI ใหม่)
     */
    public record Analysis(boolean sameKind, String overview, List<ProductNote> products, Recommendation recommendation,
                           List<Scenario> scenarios, Integer bestValueId, Integer topSpecId,
                           Instant analyzedAt, LocalDate dataAsOf, boolean cached) {

        public Analysis withCached(boolean value) {
            return new Analysis(sameKind, overview, products, recommendation, scenarios, bestValueId, topSpecId,
                    analyzedAt, dataAsOf, value);
        }
    }

    public record ProductNote(Integer id, List<String> strengths, List<String> caveats, String suitedFor) {
    }

    public record Recommendation(Integer id, String reason) {
    }

    /** "ถ้าคุณ..." -> ให้เลือก productId */
    public record Scenario(String condition, Integer productId) {
    }
}
