package com.itproject.backend.llm;

import com.itproject.backend.dto.CompareAnalysisDtos;
import com.itproject.backend.dto.CompareTableResponse;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.util.TextCuts;
import com.itproject.backend.exception.CompareAnalysisFailedException;
import com.itproject.backend.exception.LlmUnavailableException;
import com.itproject.backend.service.BrandResolver;
import com.itproject.backend.service.CompareService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * AI วิเคราะห์สินค้าที่เปรียบเทียบ (หน้า /recommendations?ids=) + ตอบคำถามเพิ่มเกี่ยวกับสินค้าชุดนั้น
 *
 * ข้อมูลที่ส่งให้ AI = ข้อมูลจาก DB ชุดเดียวกับตารางเปรียบเทียบ (CompareService) เท่านั้น
 * AI ต้องตอบ JSON ตามโครงที่กำหนด — ตรวจโครงสร้าง/รหัสสินค้า/ราคาที่อ้างถึง ไม่ผ่านหรือ Ollama ล้ม = ลองใหม่ 1 ครั้ง
 * แล้วค่อยแจ้ง "วิเคราะห์ไม่สำเร็จ" (ตารางยังแสดงได้ เพราะเป็นคนละ endpoint)
 * ผลวิเคราะห์เก็บไว้ต่อชุดสินค้า (ข้อมูลสินค้าเปลี่ยน = วิเคราะห์ใหม่เอง) ปุ่ม "วิเคราะห์ใหม่" ส่ง refresh=true
 */
@Service
public class CompareAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(CompareAnalysisService.class);

    static final int MAX_ATTEMPTS = 2;
    static final Duration CACHE_TTL = Duration.ofHours(6);
    static final int CACHE_MAX = 256;
    private static final int MAX_DESCRIPTION = 700;
    private static final String[] KEYS = {"A", "B", "C", "D", "E"};

    static final String ANALYSIS_PROMPT = """
            คุณเป็นผู้ช่วยเปรียบเทียบสินค้าไอทีเป็นภาษาไทย ได้รับ "ข้อมูล JSON" ของสินค้าที่ลูกค้ากำลังเปรียบเทียบ
            หน้าที่ของคุณคือวิเคราะห์และสรุปให้ลูกค้าตัดสินใจได้ โดยใช้ข้อมูลใน JSON เท่านั้น

            กฎที่ต้องปฏิบัติตามอย่างเคร่งครัด:
            - ใช้เฉพาะข้อมูลที่อยู่ใน JSON ห้ามใช้ความรู้ภายนอกเกี่ยวกับสินค้า แบรนด์ รุ่น หรือสเปก
            - ห้ามแต่งสเปก ราคา ตัวเลข หรือคุณสมบัติที่ไม่มีใน JSON ถ้าข้อมูลไม่พอให้เขียนตรง ๆ ว่า "ไม่มีข้อมูล" เช่น "ไม่มีข้อมูลน้ำหนัก"
            - ราคาให้เขียนตามฟิลด์ price ของสินค้านั้นทุกตัวอักษร ห้ามคำนวณหรือปัดเศษเอง
            - เรียกสินค้าด้วย shortName เท่านั้น ห้ามเรียกว่า "สินค้า A" หรือใช้ชื่ออื่น
            - specs คือสเปกที่ระบบแยกจากข้อมูลร้านแล้ว, bestBySpec บอกว่าสินค้าไหนมีค่าดีที่สุดในหัวข้อนั้น, cheapest คือสินค้าที่ราคาถูกที่สุด
            - ถ้า sameKind เป็น false แปลว่าสินค้าต่างประเภทกัน: overview ต้องบอกว่าสินค้าต่างประเภทกันจึงเปรียบเทียบกันตรง ๆ ไม่ได้
              แล้วสรุปแต่ละชิ้นแยกกัน โดยให้ recommendation เป็น null, scenarios เป็น [] , bestValue และ topSpec เป็น null
            - ตอบเป็นภาษาไทย ชื่อรุ่น หน่วย และสเปกภาษาอังกฤษใช้ตามข้อมูลได้ ห้ามใช้ภาษาจีน ญี่ปุ่น เกาหลี
            - ห้ามใช้ Markdown หรือสัญลักษณ์จัดรูปแบบ เช่น ** # `

            ตอบเป็น JSON object เดียวตามโครงนี้เท่านั้น ไม่มีข้อความอื่นนอก JSON:
            {
              "overview": "ภาพรวม 2-3 ประโยค",
              "products": [
                {"key": "A", "strengths": ["จุดเด่น 2-3 ข้อ"], "caveats": ["ข้อควรรู้ 1-2 ข้อ"], "suitedFor": "เหมาะกับใคร 1 บรรทัด"}
              ],
              "recommendation": {"key": "A", "reason": "เหตุผลที่แนะนำ อ้างอิงข้อมูลใน JSON"},
              "scenarios": [{"if": "ถ้าคุณ...", "choose": "B"}],
              "bestValue": "A",
              "topSpec": "B"
            }
            - products ต้องมีครบทุกสินค้า key ตามที่ให้มา
            - scenarios 2-3 ข้อ แต่ละข้อขึ้นต้นด้วย "ถ้าคุณ" และ choose เป็น key ของสินค้า
            - bestValue = สินค้าที่คุ้มค่าที่สุดเมื่อเทียบราคากับสเปก, topSpec = สินค้าที่สเปกสูงสุดตาม bestBySpec (ตัดสินไม่ได้ให้เป็น null)
            """;

    static final String ASK_PROMPT = """
            คุณเป็นผู้ช่วยตอบคำถามเกี่ยวกับสินค้าไอทีชุดที่ลูกค้ากำลังเปรียบเทียบ เป็นภาษาไทย
            ได้รับ JSON ที่มี products (ข้อมูลสินค้าจาก DB) และ question (คำถามของลูกค้า)

            กฎที่ต้องปฏิบัติตามอย่างเคร่งครัด:
            - ตอบจากข้อมูลใน products เท่านั้น ห้ามใช้ความรู้ภายนอก ห้ามแต่งสเปก ราคา หรือคุณสมบัติที่ไม่มีในข้อมูล
            - ถ้าข้อมูลไม่พอจะตอบ ให้บอกตรง ๆ ว่า "ไม่มีข้อมูล" ในเรื่องนั้น แล้วบอกว่ามีข้อมูลอะไรที่ใช้ตัดสินแทนได้
            - ราคาให้เขียนตามฟิลด์ price ทุกตัวอักษร เรียกสินค้าด้วย shortName
            - คำถามที่ไม่เกี่ยวกับสินค้าชุดนี้ ให้ตอบสั้น ๆ ว่าตอบได้เฉพาะเรื่องสินค้าที่กำลังเปรียบเทียบ
            - ถ้า sameKind เป็น false ให้ระวังว่าสินค้าต่างประเภทกัน เทียบกันตรง ๆ ไม่ได้
            - ตอบกระชับไม่เกิน 6 บรรทัด ภาษาไทย ห้ามใช้ภาษาจีน ญี่ปุ่น เกาหลี ห้ามใช้ Markdown ใช้ "-" นำหน้ารายการได้
            """;

    private final OllamaClient ollamaClient;
    private final CompareService compareService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();

    private record CacheEntry(CompareAnalysisDtos.Analysis analysis, Instant storedAt) {
    }

    @Autowired
    public CompareAnalysisService(OllamaClient ollamaClient, CompareService compareService, ObjectMapper objectMapper) {
        this(ollamaClient, compareService, objectMapper, Clock.systemUTC());
    }

    CompareAnalysisService(OllamaClient ollamaClient, CompareService compareService, ObjectMapper objectMapper, Clock clock) {
        this.ollamaClient = ollamaClient;
        this.compareService = compareService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    // ===================== วิเคราะห์ =====================

    public CompareAnalysisDtos.Analysis analyze(List<Integer> ids, boolean refresh) {
        List<ProductResponse> products = compareService.load(ids);
        String cacheKey = cacheKey(products);
        if (!refresh) {
            CacheEntry hit = cache.get(cacheKey);
            if (hit != null && hit.storedAt().plus(CACHE_TTL).isAfter(clock.instant())) {
                return hit.analysis().withCached(true);
            }
        }
        CompareTableResponse table = compareService.build(products);
        Payload payload = payload(products, table);
        String json = toJson(payload.body());

        RuntimeException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                String raw = ollamaClient.generateJson(ANALYSIS_PROMPT, json);
                CompareAnalysisDtos.Analysis analysis = parse(raw, payload, table, products);
                store(cacheKey, analysis);
                return analysis;
            } catch (InvalidAnalysisException | LlmUnavailableException e) {
                // LlmBusyException ไม่ลองซ้ำ — รอคิวมาแล้ว 30 วิ ลองอีกก็ชนคิวเดิม
                log.warn("compare analysis attempt {}/{} failed: {}", attempt, MAX_ATTEMPTS, e.getMessage());
                last = e;
            }
        }
        throw new CompareAnalysisFailedException("วิเคราะห์ไม่สำเร็จ", last);
    }

    /** คำตอบของ AI -> ผลวิเคราะห์ (รหัสสินค้าจริง) — โครงไม่ครบ/อ้างสินค้าที่ไม่มี/แต่งราคา = InvalidAnalysisException */
    CompareAnalysisDtos.Analysis parse(String raw, Payload payload, CompareTableResponse table, List<ProductResponse> products) {
        JsonNode root;
        try {
            root = objectMapper.readTree(stripFence(raw));
        } catch (JacksonException e) {
            throw new InvalidAnalysisException("not JSON");
        }
        if (root == null || !root.isObject()) {
            throw new InvalidAnalysisException("not a JSON object");
        }
        String overview = text(root.get("overview"));
        if (overview == null) {
            throw new InvalidAnalysisException("missing overview");
        }

        Map<String, CompareAnalysisDtos.ProductNote> notes = new LinkedHashMap<>();
        JsonNode list = root.get("products");
        if (list != null && list.isArray()) {
            for (JsonNode n : list) {
                Integer id = payload.idOf(text(n.get("key")));
                List<String> strengths = texts(n.get("strengths"), 3);
                if (id == null || strengths.isEmpty() || notes.containsKey(String.valueOf(id))) {
                    continue;
                }
                notes.put(String.valueOf(id), new CompareAnalysisDtos.ProductNote(id, strengths, texts(n.get("caveats"), 2),
                        Objects.requireNonNullElse(text(n.get("suitedFor")), "ไม่มีข้อมูล")));
            }
        }
        if (notes.size() != products.size()) {
            throw new InvalidAnalysisException("products cover " + notes.size() + "/" + products.size());
        }
        List<CompareAnalysisDtos.ProductNote> ordered = products.stream()
                .map(p -> notes.get(String.valueOf(p.getId()))).toList();

        CompareAnalysisDtos.Recommendation recommendation = null;
        List<CompareAnalysisDtos.Scenario> scenarios = List.of();
        Integer bestValue = null;
        Integer topSpec = null;
        if (table.sameKind() && products.size() > 1) {
            JsonNode rec = root.get("recommendation");
            Integer recId = rec == null ? null : payload.idOf(text(rec.get("key")));
            String reason = rec == null ? null : text(rec.get("reason"));
            if (recId == null || reason == null) {
                throw new InvalidAnalysisException("missing/unknown recommendation");
            }
            recommendation = new CompareAnalysisDtos.Recommendation(recId, reason);
            scenarios = scenarios(root.get("scenarios"), payload);
            bestValue = payload.idOf(text(root.get("bestValue")));
            topSpec = payload.idOf(text(root.get("topSpec")));
        }
        // ต่างประเภท: ไม่มีตัวแนะนำ/กรณีเลือก แม้ AI จะส่งมา (เทียบกันตรง ๆ ไม่ได้)

        CompareAnalysisDtos.Analysis analysis = new CompareAnalysisDtos.Analysis(table.sameKind(), overview, ordered,
                recommendation, scenarios, bestValue, topSpec, clock.instant(), dataAsOf(products), false);
        verifyGrounded(analysis, payload);
        return analysis;
    }

    private List<CompareAnalysisDtos.Scenario> scenarios(JsonNode node, Payload payload) {
        List<CompareAnalysisDtos.Scenario> out = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return out;
        }
        for (JsonNode n : node) {
            String condition = text(n.get("if"));
            Integer id = payload.idOf(text(n.get("choose")));
            if (condition != null && id != null && out.size() < 3) {
                out.add(new CompareAnalysisDtos.Scenario(condition, id));
            }
        }
        return out;
    }

    /** ราคาที่ AI เขียน (฿x / x บาท) ต้องเป็นราคาจริงของสินค้าชุดนี้; ห้ามมีภาษาจีน/ญี่ปุ่น/เกาหลี */
    private static void verifyGrounded(CompareAnalysisDtos.Analysis a, Payload payload) {
        List<String> texts = new ArrayList<>();
        texts.add(a.overview());
        a.products().forEach(p -> {
            texts.addAll(p.strengths());
            texts.addAll(p.caveats());
            texts.add(p.suitedFor());
        });
        if (a.recommendation() != null) texts.add(a.recommendation().reason());
        a.scenarios().forEach(s -> texts.add(s.condition()));
        for (String t : texts) {
            if (NarrationSanitizer.containsCjk(t)) {
                throw new InvalidAnalysisException("CJK characters");
            }
            for (BigDecimal price : mentionedPrices(t)) {
                if (payload.prices().stream().noneMatch(p -> p.compareTo(price) == 0)) {
                    throw new InvalidAnalysisException("price " + price + " is not in the data");
                }
            }
        }
    }

    private static final Pattern PRICE = Pattern.compile("฿\\s?(\\d[\\d,]*(?:\\.\\d+)?)|(\\d[\\d,]*(?:\\.\\d+)?)\\s?บาท");

    static List<BigDecimal> mentionedPrices(String text) {
        List<BigDecimal> out = new ArrayList<>();
        if (text == null) return out;
        Matcher m = PRICE.matcher(text);
        while (m.find()) {
            String n = (m.group(1) != null ? m.group(1) : m.group(2)).replace(",", "");
            try {
                out.add(new BigDecimal(n));
            } catch (NumberFormatException ignored) {
                // ไม่ใช่ตัวเลข — ข้าม
            }
        }
        return out;
    }

    // ===================== ถามเพิ่ม =====================

    public CompareAnalysisDtos.AskResponse ask(List<Integer> ids, String question) {
        List<ProductResponse> products = compareService.load(ids);
        CompareTableResponse table = compareService.build(products);
        Payload payload = payload(products, table);
        Map<String, Object> body = new LinkedHashMap<>(payload.body());
        body.put("question", question.trim());
        String json = toJson(body);

        RuntimeException last = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                String answer = NarrationSanitizer.stripMarkdown(ollamaClient.generate(ASK_PROMPT, json)).trim();
                if (answer.isEmpty() || NarrationSanitizer.containsCjk(answer)) {
                    throw new InvalidAnalysisException("empty answer or CJK characters");
                }
                for (BigDecimal price : mentionedPrices(answer)) {
                    if (payload.prices().stream().noneMatch(p -> p.compareTo(price) == 0)) {
                        throw new InvalidAnalysisException("price " + price + " is not in the data");
                    }
                }
                return new CompareAnalysisDtos.AskResponse(answer);
            } catch (InvalidAnalysisException | LlmUnavailableException e) {
                log.warn("compare ask attempt {}/{} failed: {}", attempt, MAX_ATTEMPTS, e.getMessage());
                last = e;
            }
        }
        throw new CompareAnalysisFailedException("ตอบคำถามไม่สำเร็จ", last);
    }

    // ===================== ข้อมูลที่ส่งให้ AI =====================

    /** body = JSON ที่ส่ง, keyToId = "A" -> รหัสสินค้า, prices = ราคาจริงทั้งหมด (ใช้ตรวจราคาที่ AI อ้าง) */
    record Payload(Map<String, Object> body, Map<String, Integer> keyToId, List<BigDecimal> prices) {
        Integer idOf(String key) {
            return key == null ? null : keyToId.get(key.trim().toUpperCase());
        }
    }

    Payload payload(List<ProductResponse> products, CompareTableResponse table) {
        Map<String, Integer> keyToId = new LinkedHashMap<>();
        Map<Integer, String> idToKey = new LinkedHashMap<>();
        List<Map<String, Object>> items = new ArrayList<>();
        List<BigDecimal> prices = new ArrayList<>();
        for (int i = 0; i < products.size(); i++) {
            ProductResponse p = products.get(i);
            String key = KEYS[i];
            keyToId.put(key, p.getId());
            idToKey.put(p.getId(), key);
            CompareTableResponse.Product head = table.products().get(i);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", key);
            item.put("shortName", shortName(p.getProductName()));
            item.put("name", p.getProductName());
            // ไม่รู้แบรนด์ = ไม่ส่งฟิลด์ (ไม่ให้ AI เขียน "แบรนด์ Unknown")
            if (BrandResolver.isKnown(p.getBrand())) item.put("brand", p.getBrand());
            item.put("type", head.kindLabel());
            item.put("category", head.categoryLabel());
            String price = CompareService.priceText(p);
            item.put("price", price == null ? "ไม่มีข้อมูล" : price);
            Map<String, String> specs = new LinkedHashMap<>();
            for (CompareTableResponse.Row row : table.rows()) {
                if (!row.group().equals("basic") && row.values().get(i) != null) {
                    specs.put(row.label(), row.values().get(i));
                }
            }
            item.put("specs", specs);
            String description = LlmProductFact.clarifySubscriptionTerms(p.getSpecification());
            if (description != null && !description.isBlank()) {
                item.put("description", description.length() <= MAX_DESCRIPTION ? description
                        : description.substring(0, MAX_DESCRIPTION) + "…");
            }
            items.add(item);
            if (p.getPriceMin() != null) prices.add(p.getPriceMin());
            if (p.getPriceMax() != null) prices.add(p.getPriceMax());
        }
        Map<String, List<String>> bestBySpec = new LinkedHashMap<>();
        for (CompareTableResponse.Row row : table.rows()) {
            if (!row.best().isEmpty() && !row.key().equals("price")) {
                bestBySpec.put(row.label(), row.best().stream().map(i -> KEYS[i]).toList());
            }
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sameKind", table.sameKind());
        body.put("products", items);
        body.put("cheapest", table.cheapestIds().stream().map(idToKey::get).filter(Objects::nonNull).toList());
        body.put("bestBySpec", bestBySpec);
        return new Payload(body, keyToId, prices);
    }

    /** ชื่อสั้นสำหรับให้ AI เรียก: ตัดคำนำหน้าประเภทสินค้าของ JIB และส่วนหลัง " - " (สี/สเปก) */
    static String shortName(String name) {
        if (name == null) return "";
        String s = name.replaceFirst("^[^(]*\\([^)\\u0E00-\\u0E7F]*[\\u0E00-\\u0E7F][^)]*\\)\\s*", "");
        s = TextCuts.withoutTrailingParenthesis(TextCuts.beforeSpacedDash(s)).trim();
        String[] words = s.split("\\s+");
        return words.length <= 7 ? s : String.join(" ", java.util.Arrays.copyOf(words, 7));
    }

    // ===================== ที่เก็บผล =====================

    /** ชุดสินค้า (ไม่สนลำดับ) + ข้อมูลที่ส่งให้ AI — ราคา/สเปกเปลี่ยน = คีย์ใหม่ วิเคราะห์ใหม่เอง */
    static String cacheKey(List<ProductResponse> products) {
        return products.stream()
                .sorted(Comparator.comparing(ProductResponse::getId))
                .map(p -> p.getId() + ":" + Objects.hash(p.getProductName(), p.getSpecification(), p.getPriceMin(), p.getPriceMax(),
                        p.getBrand(), p.getCategory()))
                .collect(Collectors.joining(","));
    }

    private void store(String key, CompareAnalysisDtos.Analysis analysis) {
        Instant now = clock.instant();
        cache.values().removeIf(e -> !e.storedAt().plus(CACHE_TTL).isAfter(now));
        if (cache.size() >= CACHE_MAX) {
            cache.entrySet().stream().min(Map.Entry.comparingByValue(Comparator.comparing(CacheEntry::storedAt)))
                    .ifPresent(oldest -> cache.remove(oldest.getKey()));
        }
        cache.put(key, new CacheEntry(analysis, now));
    }

    // ===================== ช่วย =====================

    private static LocalDate dataAsOf(List<ProductResponse> products) {
        return products.stream().map(ProductResponse::getPriceAsOf).filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
    }

    /** บางโมเดลห่อ JSON ด้วย ```json ... ``` แม้สั่ง format=json */
    private static String stripFence(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        if (s.startsWith("```")) {
            s = CodeFence.strip(s);
        }
        return s;
    }

    private static String text(JsonNode node) {
        if (node == null || node.isNull() || !node.isString()) return null;
        String s = NarrationSanitizer.stripMarkdown(node.asString()).trim();
        return s.isEmpty() ? null : s;
    }

    private static List<String> texts(JsonNode node, int max) {
        List<String> out = new ArrayList<>();
        if (node == null || !node.isArray()) return out;
        Set<String> seen = new HashSet<>();
        for (JsonNode n : node) {
            String s = text(n);
            if (s != null && seen.add(s) && out.size() < max) out.add(s);
        }
        return out;
    }

    private String toJson(Object body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JacksonException e) {
            throw new IllegalStateException("Failed to serialize compare payload", e);
        }
    }

    /** คำตอบของ AI ใช้ไม่ได้ (โครงไม่ครบ/อ้างข้อมูลที่ไม่มี) -> ลองใหม่ */
    static final class InvalidAnalysisException extends RuntimeException {
        InvalidAnalysisException(String message) {
            super(message);
        }
    }
}
