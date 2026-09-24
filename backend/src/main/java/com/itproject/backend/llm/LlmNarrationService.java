package com.itproject.backend.llm;

import com.itproject.backend.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * จุดเดียวที่ทุกโหมดเรียกใช้เพื่อขอคำอธิบายภาษาไทยจาก LLM
 * หน้าที่ของ LLM คือ "เรียบเรียง" ข้อมูลที่ rule engine ตัดสินใจแล้วเท่านั้น ห้ามเลือกสินค้าเอง ห้ามใช้ความรู้ภายนอก
 */
@Service
public class LlmNarrationService {

    private static final Logger log = LoggerFactory.getLogger(LlmNarrationService.class);

    private static final String SYSTEM_PROMPT = """
            คุณเป็นผู้ช่วยอธิบายข้อมูลสินค้าเป็นภาษาไทย หน้าที่ของคุณคือนำ "ข้อมูล JSON" ที่ได้รับมาเรียบเรียงเป็นภาษาพูดที่เข้าใจง่ายสำหรับลูกค้าเท่านั้น

            กฎที่ต้องปฏิบัติตามอย่างเคร่งครัด:
            - อธิบายเฉพาะข้อมูลที่ปรากฏอยู่ใน JSON ที่ให้มาเท่านั้น
            - ห้ามใช้ความรู้ที่คุณมีอยู่ก่อนเกี่ยวกับสินค้า แบรนด์ หรือสเปกใด ๆ ทั้งสิ้น
            - ห้ามเพิ่มเติม ราคา สเปก แบรนด์ ชื่อสินค้า ประสิทธิภาพ หรือความคิดเห็นที่ไม่มีอยู่ใน JSON โดยเด็ดขาด
            - ห้ามเดาหรือสมมติข้อมูลที่ขาดหายไป หากข้อมูลไม่เพียงพอที่จะตอบส่วนใด ให้บอกตรง ๆ ว่าข้อมูลไม่เพียงพอ
            - หน้าที่ของคุณคือเรียบเรียงคำอธิบาย ไม่ใช่การเลือกหรือคัดกรองสินค้าเอง (ระบบเลือกให้แล้ว)
            - หากเป็นการเปรียบเทียบสินค้า ให้อธิบายความแตกต่างจากฟิลด์ที่ให้มาเท่านั้น และพูดแบบมีเงื่อนไข เช่น "หากให้ความสำคัญกับ RAM สินค้า A มี RAM สูงกว่า B ตามข้อมูลที่แสดง" ห้ามสรุปแบบเหมารวมว่าสินค้าใดดีกว่าทุกด้าน
            - อธิบายให้ครบถ้วนทุกสินค้าที่ให้มา แต่เขียนให้กระชับ ไม่ยืดเยื้อหรือใส่รายละเอียดปลีกย่อยเกินความจำเป็น
            - ตอบเป็นภาษาไทยล้วน ความยาวพอเหมาะ ไม่ต้องทวนโครงสร้าง JSON กลับมา
            """;

    private final OllamaClient ollamaClient;
    private final ProductRepository productRepository;
    private final ObjectMapper objectMapper;

    public LlmNarrationService(OllamaClient ollamaClient, ProductRepository productRepository, ObjectMapper objectMapper) {
        this.ollamaClient = ollamaClient;
        this.productRepository = productRepository;
        this.objectMapper = objectMapper;
    }

    public String explainRecommendation(RecommendationLlmPayload payload) {
        return explain(payload, payload.products());
    }

    public String explainComparison(ComparisonLlmPayload payload) {
        return explain(payload, payload.products());
    }

    private String explain(Object payload, List<LlmProductFact> products) {
        String json = toJson(payload);
        String narration = ollamaClient.generate(SYSTEM_PROMPT, json);

        if (introducesUnauthorizedName(narration, products)) {
            log.warn("LLM narration referenced a product/brand name not present in the supplied payload — falling back to templated text");
            return buildFallbackNarration(products);
        }
        return narration;
    }

    private String toJson(Object payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize LLM payload", e);
        }
    }

    /**
     * ตัวป้องกันชั้นสอง (backstop) แบบง่าย: เช็คว่าคำตอบของ LLM พูดถึงแบรนด์อื่นที่ "รู้จัก" อยู่ในหมวดเดียวกัน
     * แต่ไม่ได้อยู่ใน payload ที่ส่งไปหรือไม่ — ไม่ใช่ NLP validator ที่ซับซ้อน เป็นแค่ substring check
     */
    private boolean introducesUnauthorizedName(String narration, List<LlmProductFact> products) {
        if (products.isEmpty()) {
            return false;
        }
        String lowerNarration = narration.toLowerCase(Locale.ROOT);

        Set<String> allowedBrands = products.stream()
                .map(LlmProductFact::brand)
                .filter(b -> b != null && !b.isBlank())
                .map(b -> b.toLowerCase(Locale.ROOT))
                .collect(Collectors.toCollection(HashSet::new));

        List<String> categories = products.stream()
                .map(LlmProductFact::category)
                .filter(c -> c != null && !c.isBlank())
                .distinct()
                .toList();
        if (categories.isEmpty()) {
            return false;
        }

        Set<String> knownBrandsInCategories = productRepository.countBrandsByCategories(categories).stream()
                .map(ProductRepository.BrandCount::getBrand)
                .filter(b -> b != null && !b.isBlank())
                .map(b -> b.toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());

        for (String knownBrand : knownBrandsInCategories) {
            if (!allowedBrands.contains(knownBrand) && lowerNarration.contains(knownBrand)) {
                return true;
            }
        }
        return false;
    }

    private String buildFallbackNarration(List<LlmProductFact> products) {
        if (products.isEmpty()) {
            return "ไม่พบสินค้าที่ตรงกับเงื่อนไขในขณะนี้";
        }
        String items = products.stream()
                .map(p -> {
                    String price = p.priceMin() != null ? p.priceMin().toPlainString() + " บาท" : "ไม่ระบุราคา";
                    String brand = p.brand() != null ? p.brand() : "ไม่ระบุแบรนด์";
                    return p.productName() + " (" + brand + ", " + price + ")";
                })
                .collect(Collectors.joining(", "));
        return "จากข้อมูลที่มี พบสินค้าที่เกี่ยวข้องดังนี้: " + items;
    }
}
