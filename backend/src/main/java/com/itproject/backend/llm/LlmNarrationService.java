package com.itproject.backend.llm;

import com.itproject.backend.exception.LlmBusyException;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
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
            - ห้ามพูดถึงการรับประกัน (ประกันศูนย์ ประกันศูนย์ไทย ประกันร้าน ฯลฯ) เว้นแต่ข้อมูลสินค้าระบุไว้ และให้เขียนตามที่ระบุเท่านั้น
              ตัวอย่าง: สเปกมี "Warranty : 1 Year" ให้เขียนว่า "รับประกัน 1 ปี" ห้ามเติมว่าเป็นประกันศูนย์ไทยหรือประกันร้าน
            - ห้ามใช้คำโฆษณาหรือคำบรรยายคุณภาพที่ไม่มีอยู่ในข้อมูลสินค้า เช่น "เสียงชัดเจน" "คุณภาพดีเยี่ยม" "คุ้มค่า" "ทนทาน"
              ใช้ได้เฉพาะเมื่อข้อมูลสินค้ามีคำนั้นอยู่แล้ว (เช่น สเปกเขียน "Clear stereo sound" จึงเขียนว่าเสียงชัดได้)
            - สินค้าที่ไม่มีฟิลด์ brand ให้ข้ามเรื่องแบรนด์ของสินค้านั้นไปเงียบ ๆ ไม่ต้องพูดถึงแบรนด์เลย
              ห้ามเขียนข้อความใดที่บอกว่าไม่มีข้อมูลแบรนด์ ทั้งในวงเล็บ ในประโยค หรือเป็นบรรทัดแยก
              ตัวอย่างที่ห้ามเขียน: "(ไม่ระบุแบรนด์)" "แบรนด์: ไม่ระบุ" "ไม่มีแบรนด์" "ไม่ทราบแบรนด์" "Unknown"
            - ห้ามเดาหรือสมมติข้อมูลที่ขาดหายไป หากข้อมูลไม่เพียงพอที่จะตอบส่วนใด ให้บอกตรง ๆ ว่าข้อมูลไม่เพียงพอ
              (ยกเว้นเรื่องแบรนด์ ซึ่งให้ข้ามไปเงียบ ๆ ตามกฎข้อก่อนหน้า)
            - หน้าที่ของคุณคือเรียบเรียงคำอธิบาย ไม่ใช่การเลือกหรือคัดกรองสินค้าเอง (ระบบเลือกให้แล้ว)
            - หากเป็นการเปรียบเทียบสินค้า ให้อธิบายความแตกต่างจากฟิลด์ที่ให้มาเท่านั้น และพูดแบบมีเงื่อนไข เช่น "หากให้ความสำคัญกับ RAM สินค้า A มี RAM สูงกว่า B ตามข้อมูลที่แสดง" ห้ามสรุปแบบเหมารวมว่าสินค้าใดดีกว่าทุกด้าน
            - อธิบายให้ครบถ้วนทุกสินค้าที่ให้มา แต่เขียนให้กระชับ ไม่ยืดเยื้อหรือใส่รายละเอียดปลีกย่อยเกินความจำเป็น
            - ชื่อสีให้คัดลอกตามที่เขียนในชื่อสินค้าตรง ๆ เป็นภาษาอังกฤษ ห้ามแปลเป็นภาษาไทย ห้ามตีความเป็นสีอื่น ถ้าไม่แน่ใจให้ไม่ต้องพูดถึงสี
              ตัวอย่าง: ชื่อสินค้ามี "(Matte Gray)" ให้เขียนว่า "Matte Gray" ห้ามเขียนว่า "สีเทา" หรือ "สีเงินเงา"
            - ห้ามนับหรือระบุจำนวนสินค้าเอง (เช่น "มี 4 รุ่น") ให้อธิบายทีละรายการไปเลย
            - ถ้ามี requestedFeatures (คุณสมบัติที่ลูกค้าขอ) ให้บอกในคำอธิบายของสินค้าแต่ละชิ้นว่าตรงกับคุณสมบัติข้อไหน
              โดยใช้เฉพาะรายการใน matchedFeatures ของสินค้านั้นเท่านั้น ห้ามตัดสินเองว่าสินค้าตรงคุณสมบัติใด
              สินค้าที่ไม่มี matchedFeatures หรือเป็นรายการว่าง ให้บอกตรง ๆ ว่ายังไม่พบข้อมูลว่าตรงกับคุณสมบัติที่ขอ
            - ตอบเป็นภาษาไทยเป็นหลัก ชื่อแบรนด์ รุ่น หน่วย และสเปกภาษาอังกฤษใช้ตามข้อมูลได้ ห้ามใช้ภาษาอื่น เช่น จีน ญี่ปุ่น เกาหลี
            - ห้ามใช้ Markdown หรือสัญลักษณ์จัดรูปแบบ เช่น ** # ` ให้ตอบเป็นข้อความธรรมดา ขึ้นบรรทัดใหม่และใช้ "-" นำหน้ารายการได้
            - ไม่ต้องทวนโครงสร้าง JSON กลับมา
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
        if (ollamaClient.isDisabled()) {
            // ปิด LLM ไว้ (llm.enabled=false) — ยังแนะนำ/เปรียบเทียบได้ ใช้ข้อความแม่แบบแทนคำอธิบายจาก AI
            return buildFallbackNarration(products);
        }
        String json = toJson(payload);
        String raw;
        try {
            raw = ollamaClient.generate(SYSTEM_PROMPT, json);
        } catch (LlmUnavailableException | LlmBusyException e) {
            // Ollama ต่อไม่ได้ (เครื่องที่รันโมเดลปิด/หลุด tailnet) หรือคิวเต็ม — สินค้ายังหาได้ ไม่ต้องทำทั้งคำขอล้ม 503
            log.warn("LLM narration unavailable ({}) — falling back to templated text", e.getMessage());
            return buildFallbackNarration(products);
        }
        String narration = NarrationSanitizer.stripMissingBrandNotes(NarrationSanitizer.stripMarkdown(raw));

        if (NarrationSanitizer.mentionsMissingBrand(narration)) {
            // ตัดแบบวงเล็บ/บรรทัดแยกไปแล้ว ที่เหลืออยู่กลางประโยคตัดไม่ได้โดยไม่ให้ประโยคพัง
            log.warn("LLM narration said a product has no brand — falling back to templated text");
            return buildFallbackNarration(products);
        }
        if (NarrationSanitizer.containsCjk(narration)) {
            log.warn("LLM narration contained CJK characters — falling back to templated text");
            return buildFallbackNarration(products);
        }
        Set<String> unauthorizedBrands = findUnauthorizedBrands(narration, json, products);
        if (!unauthorizedBrands.isEmpty()) {
            log.warn("LLM narration mentioned brand(s) not present in the payload {} — falling back to templated text",
                    unauthorizedBrands);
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
     * ตัวป้องกันชั้นสอง (backstop) แบบง่าย: หาแบรนด์ที่คำตอบของ LLM พูดถึง แต่ไม่มีอยู่ใน payload ที่ส่งไป
     * แบรนด์ที่ตรวจ = แบรนด์ใน DB ของหมวดที่เกี่ยวข้อง + แบรนด์ไอทีทั่วไป (BrandDictionary เช่น Apple ที่ DB ไม่มี)
     * ถือว่า "อนุญาต" ถ้าคำนั้น (หรือคำที่สื่อถึง เช่น Office/MS 365 -> Microsoft) ปรากฏที่ไหนก็ได้ใน payload
     * (ชื่อสินค้า/สเปก/เงื่อนไข) — คำตอบที่เขียน "Microsoft Office" จากสเปก "Office 2024 + MS 365" จึงผ่าน
     * เทียบแบบทั้งคำ ไม่สนตัวพิมพ์ ไม่ใช่ NLP validator ที่ซับซ้อน
     */
    private Set<String> findUnauthorizedBrands(String narration, String payloadJson, List<LlmProductFact> products) {
        List<String> categories = products.stream()
                .map(LlmProductFact::category)
                .filter(c -> c != null && !c.isBlank())
                .distinct()
                .toList();

        Set<String> candidates = new LinkedHashSet<>(BrandDictionary.WELL_KNOWN_BRANDS);
        if (!categories.isEmpty()) {
            productRepository.countBrandsByCategories(categories).stream()
                    .map(ProductRepository.BrandCount::getBrand)
                    .filter(BrandDictionary::isRealBrand)
                    .forEach(candidates::add);
        }

        Set<String> offending = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String brand : candidates) {
            if (BrandDictionary.mentions(narration, brand) && !BrandDictionary.isCoveredBy(payloadJson, brand)) {
                offending.add(brand);
            }
        }
        return offending;
    }

    private String buildFallbackNarration(List<LlmProductFact> products) {
        if (products.isEmpty()) {
            return "ไม่พบสินค้าที่ตรงกับเงื่อนไขในขณะนี้";
        }
        String items = products.stream()
                .map(p -> {
                    String price = p.priceMin() != null ? formatPrice(p.priceMin()) + " บาท" : "ไม่ระบุราคา";
                    // ไม่มีแบรนด์จริง (LlmProductFact.from ตัด "Unknown" ทิ้งแล้ว) -> ไม่พูดถึงแบรนด์เลย
                    String matched = p.matchedFeatures() == null ? ""
                            : p.matchedFeatures().isEmpty() ? ", ยังไม่พบข้อมูลว่าตรงคุณสมบัติที่ขอ"
                            : ", ตรงกับ: " + String.join(", ", p.matchedFeatures());
                    return p.productName() + " (" + (p.brand() != null ? p.brand() + ", " : "") + price + matched + ")";
                })
                .collect(Collectors.joining(", "));
        return "จากข้อมูลที่มี พบสินค้าที่เกี่ยวข้องดังนี้: " + items;
    }

    // DecimalFormat ไม่ thread-safe จึงสร้างใหม่ทุกครั้ง: 32990.0 -> "32,990"
    private static String formatPrice(BigDecimal price) {
        return new DecimalFormat("#,##0.##").format(price);
    }
}
