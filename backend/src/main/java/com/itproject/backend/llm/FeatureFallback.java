package com.itproject.backend.llm;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI สำรองเลือกคุณสมบัติจากคำถาม — ใช้เมื่อกฎ (RecommendationQueryParser) หาคุณสมบัติไม่เจอเลย แต่คำถามมีคำที่กฎไม่รู้จัก
 * เช่น "หูฟังไว้ฟังเพลงคลาสสิกตอนนั่งรถไฟ" -> AI อาจเลือก NOISE_CANCELLING
 *  - เลือกได้เฉพาะ key ในพจนานุกรม ProductFeature เท่านั้น ตอบนอกรายการ = ทิ้ง
 *  - AI ล้ม/ไม่ว่าง/ตอบผิดรูปแบบ = คืนรายการว่าง (แชทยังทำงานต่อแบบไม่มีคุณสมบัติ)
 *  - AI ไม่ได้เลือกสินค้า — แค่บอกว่าคำถามต้องการคุณสมบัติไหน การจัดอันดับยังทำด้วยโค้ดจากข้อมูลใน DB
 */
@Component
public class FeatureFallback {

    private static final Logger log = LoggerFactory.getLogger(FeatureFallback.class);
    static final int MAX_FEATURES = 3;

    static final String PROMPT = """
            คุณช่วยตีความคำถามของลูกค้าที่กำลังหาสินค้าไอที ว่าต้องการ "คุณสมบัติ" ข้อไหนบ้าง
            ได้รับ JSON ที่มี question (คำถามของลูกค้า) และ features (รายการคุณสมบัติที่ระบบรองรับ: key, label, description)

            กฎ:
            - เลือกได้เฉพาะ key ที่อยู่ใน features เท่านั้น ห้ามสร้าง key ใหม่
            - เลือกเฉพาะข้อที่คำถามสื่อถึงชัดเจน ไม่เกิน 3 ข้อ ถ้าไม่มีข้อไหนตรงให้ตอบรายการว่าง
            - ไม่ต้องสนใจประเภทสินค้า แบรนด์ หรือราคา (ระบบจัดการเองแล้ว)
            - ตอบเป็น JSON object เดียวเท่านั้น รูปแบบ {"features": ["KEY1", "KEY2"]} ไม่มีข้อความอื่น
            """;

    private final OllamaClient ollamaClient;
    private final ObjectMapper objectMapper;

    public FeatureFallback(OllamaClient ollamaClient, ObjectMapper objectMapper) {
        this.ollamaClient = ollamaClient;
        this.objectMapper = objectMapper;
    }

    public List<ProductFeature> infer(String question) {
        try {
            String raw = ollamaClient.generateJson(PROMPT, payload(question));
            return parse(raw);
        } catch (RuntimeException e) {
            // LlmUnavailable / LlmBusy / JSON เสีย — ไม่ให้แชทพัง ทำงานต่อแบบไม่มีคุณสมบัติ
            log.warn("feature fallback skipped: {}", e.toString());
            return List.of();
        }
    }

    private String payload(String question) {
        List<Map<String, String>> features = new ArrayList<>();
        for (ProductFeature f : ProductFeature.values()) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("key", f.name());
            item.put("label", f.label());
            item.put("description", f.description());
            features.add(item);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("question", question);
        body.put("features", features);
        return objectMapper.writeValueAsString(body);
    }

    /** เก็บเฉพาะ key ที่อยู่ในพจนานุกรม (ไม่สนตัวพิมพ์) ไม่ซ้ำ ไม่เกิน 3 ข้อ — นอกรายการทิ้ง */
    List<ProductFeature> parse(String raw) {
        String text = raw == null ? "" : raw.trim().replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
        JsonNode root = objectMapper.readTree(text);
        JsonNode list = root == null ? null : root.get("features");
        if (list == null || !list.isArray()) {
            return List.of();
        }
        List<ProductFeature> out = new ArrayList<>();
        for (JsonNode n : list) {
            if (n.isString()) {
                ProductFeature.fromKey(n.asString()).filter(f -> !out.contains(f)).ifPresent(out::add);
            }
            if (out.size() == MAX_FEATURES) {
                break;
            }
        }
        return out;
    }
}
