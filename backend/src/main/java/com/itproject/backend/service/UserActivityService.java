package com.itproject.backend.service;

import com.itproject.backend.dto.HistoryDtos;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.AiChat;
import com.itproject.backend.entity.AiChatMessage;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.UserActivity;
import com.itproject.backend.entity.UserActivity.Source;
import com.itproject.backend.entity.UserActivity.Type;
import com.itproject.backend.llm.RecommendationQueryParser;
import com.itproject.backend.repository.AiChatMessageRepository;
import com.itproject.backend.repository.AiChatRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserActivityRepository;
import com.itproject.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * ประวัติการค้นหา/เข้าชม (หน้า /history) — บันทึกเฉพาะผู้ที่ล็อกอิน และทุกการอ่าน/ลบผูกกับผู้ใช้ปัจจุบันเสมอ
 * แบ่งวันตามเวลาไทย (Asia/Bangkok)
 *
 * การบันทึก:
 *  - ค้นหาผ่าน AI (ช่องค้นหา navbar / แชทแนะนำ): หมวด + งบจาก criteria ที่ AI ใช้ค้นจริง
 *  - ค้นหาหน้าหมวดหมู่: แยกหมวด/งบจากคำค้นด้วย parser เดียวกับ AI ถ้าไม่ได้หมวดใช้หมวดที่เจอมากสุดในผลค้นหา 20 ชิ้นแรก
 *  - เข้าชมหน้าสินค้า: ชื่อ/หมวด/ราคา ณ ตอนนั้น
 *  - กันซ้ำ: คำค้นเดิมภายใน 1 นาที (แชทเดียวกัน) / สินค้าเดิมภายใน 30 นาที บันทึกครั้งเดียว
 *  - บทสนทนากับ AI (หน้าเว็บส่งรหัสแชทมา): เก็บคำถาม + คำตอบ + สินค้าที่แนะนำ ณ ตอนนั้น ทุกข้อความ (ไม่กันซ้ำ)
 *    หน้า /history เปิดอ่านย้อนหลังได้อย่างเดียว — คำถามของแชทเดียวกันในวันเดียวกันรวมเป็นรายการเดียว
 */
@Service
public class UserActivityService {

    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    static final Duration SEARCH_DEDUP = Duration.ofMinutes(1);
    static final Duration VIEW_DEDUP = Duration.ofMinutes(30);
    static final int CATEGORY_SAMPLE = 20;
    static final int MAX_QUERY_LENGTH = 500;
    /** ข้อความที่บันทึกแทนการกดปุ่ม "แนะนำอัตโนมัติ" (ตรงกับฟองข้อความของหน้าแชท) */
    public static final String AUTO_RECOMMEND_TEXT = "แนะนำอัตโนมัติ";
    /** ตรงกับข้อความของหน้าแชทเมื่อ backend ไม่ส่ง message มา */
    static final String NOT_UNDERSTOOD_TEXT = "ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า";
    /** รหัสแชทจากหน้าเว็บ (UUID) — รูปแบบอื่นไม่บันทึกบทสนทนา */
    private static final Pattern CHAT_KEY = Pattern.compile("[A-Za-z0-9-]{8,64}");
    private static final TypeReference<List<ProductResponse>> PRODUCT_LIST = new TypeReference<>() {
    };
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final Logger log = LoggerFactory.getLogger(UserActivityService.class);

    private final UserActivityRepository activities;
    private final UserRepository users;
    private final ProductRepository products;
    private final ProductService productService;
    private final CategoryService categories;
    private final RecommendationQueryParser queryParser;
    private final AiChatRepository chats;
    private final AiChatMessageRepository chatMessages;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Autowired
    public UserActivityService(UserActivityRepository activities, UserRepository users, ProductRepository products,
                               ProductService productService, CategoryService categories,
                               RecommendationQueryParser queryParser, AiChatRepository chats,
                               AiChatMessageRepository chatMessages, ObjectMapper objectMapper) {
        this(activities, users, products, productService, categories, queryParser, chats, chatMessages, objectMapper,
                Clock.systemUTC());
    }

    UserActivityService(UserActivityRepository activities, UserRepository users, ProductRepository products,
                        ProductService productService, CategoryService categories,
                        RecommendationQueryParser queryParser, AiChatRepository chats,
                        AiChatMessageRepository chatMessages, ObjectMapper objectMapper, Clock clock) {
        this.activities = activities;
        this.users = users;
        this.products = products;
        this.productService = productService;
        this.categories = categories;
        this.queryParser = queryParser;
        this.chats = chats;
        this.chatMessages = chatMessages;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    // ===================== บันทึก =====================

    /** หลังตอบคำถาม AI แล้ว (ไม่มีรหัสแชท = ไม่เก็บบทสนทนา) */
    @Transactional
    public void recordAiSearch(String message, RecommendationResponse response) {
        recordAiSearch(message, response, null);
    }

    /**
     * หลังตอบคำถาม AI แล้ว — ไม่ได้ล็อกอินไม่บันทึก, บันทึกพลาดก็ไม่กระทบผลค้นหา
     * chatKey = รหัสแชทจากหน้าเว็บ: เก็บคำถาม + คำตอบต่อท้ายแชทนั้น (null / รูปแบบผิด = บันทึกแค่คำค้น)
     */
    @Transactional
    public void recordAiSearch(String message, RecommendationResponse response, String chatKey) {
        try {
            currentUserIfAny().ifPresent(user -> {
                Long chatId = appendToChat(user.getId(), chatKey, message, response);
                RecommendationCriteria criteria = response == null ? null : response.getCriteria();
                String category = criteria != null && criteria.category() != null ? criteria.category()
                        : majorityCategory(response == null ? null : response.getProducts());
                saveSearch(user.getId(), Source.AI, message, category,
                        criteria == null ? null : criteria.minPrice(), criteria == null ? null : criteria.maxPrice(), chatId);
            });
        } catch (RuntimeException e) {
            log.warn("record AI search failed: {}", e.toString());
        }
    }

    /** ปุ่ม "แนะนำอัตโนมัติ" ในแชท — บันทึกเฉพาะเมื่อมีรหัสแชท (เดิมไม่ได้บันทึกเป็นประวัติการค้นหา) */
    @Transactional
    public void recordAutoRecommend(RecommendationResponse response, String chatKey) {
        if (!validChatKey(chatKey)) {
            return;
        }
        recordAiSearch(AUTO_RECOMMEND_TEXT, response, chatKey);
    }

    /** ต่อคำถาม + คำตอบท้ายแชท (แชทใหม่ = สร้าง) — คืน id ของแชท หรือ null เมื่อไม่ได้เก็บ */
    private Long appendToChat(Long userId, String chatKey, String message, RecommendationResponse response) {
        String text = normalise(message);
        if (!validChatKey(chatKey) || text.isEmpty()) {
            return null;
        }
        Instant now = clock.instant();
        AiChat chat = chats.findByUserIdAndClientKey(userId, chatKey).orElseGet(() -> {
            AiChat created = new AiChat();
            created.setUserId(userId);
            created.setClientKey(chatKey);
            created.setCreatedAt(now);
            return created;
        });
        chat.setUpdatedAt(now);
        chat = chats.save(chat);
        chatMessages.save(message(chat.getId(), AiChatMessage.Role.USER, text, null, now));
        List<ProductResponse> found = response == null ? null : response.getProducts();
        String productsJson = found == null || found.isEmpty() ? null : objectMapper.writeValueAsString(found);
        chatMessages.save(message(chat.getId(), AiChatMessage.Role.BOT, botText(response), productsJson, now));
        return chat.getId();
    }

    private static AiChatMessage message(Long chatId, AiChatMessage.Role role, String text, String productsJson, Instant at) {
        AiChatMessage m = new AiChatMessage();
        m.setChatId(chatId);
        m.setRole(role);
        m.setText(text);
        m.setProducts(productsJson);
        m.setCreatedAt(at);
        return m;
    }

    /** ข้อความตอบแบบเดียวกับที่หน้าแชทแสดง: ไม่เข้าใจ = message, เข้าใจ = message + คำอธิบายของ AI */
    static String botText(RecommendationResponse response) {
        if (response == null) {
            return null;
        }
        if (!response.isUnderstood()) {
            return response.getMessage() != null ? response.getMessage() : NOT_UNDERSTOOD_TEXT;
        }
        String text = Stream.of(response.getMessage(), response.getNarration())
                .filter(s -> s != null && !s.isEmpty())
                .collect(Collectors.joining("\n\n"));
        return text.isEmpty() ? null : text;
    }

    static boolean validChatKey(String chatKey) {
        return chatKey != null && CHAT_KEY.matcher(chatKey).matches();
    }

    /** ค้นหาจากหน้าหมวดหมู่ (frontend แจ้งมาตอนกดค้นหา) */
    @Transactional
    public void recordCategorySearch(String query) {
        User user = currentUser();
        RecommendationQueryParser.ParsedQuery parsed = queryParser.parse(query);
        String category = parsed.category() != null ? parsed.category()
                : majorityCategory(productService.getProducts(null, null, null, null, query.trim(),
                        PageRequest.of(0, CATEGORY_SAMPLE)).getContent());
        saveSearch(user.getId(), Source.CATEGORY, query, category, parsed.minPrice(), parsed.maxPrice(), null);
    }

    /** เปิดหน้ารายละเอียดสินค้า — สินค้าไม่มีแล้วก็ข้ามเงียบ ๆ */
    @Transactional
    public void recordView(Integer productId) {
        User user = currentUser();
        Optional<Product> found = products.findById(productId);
        if (found.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        boolean recent = activities.findFirstByUserIdAndTypeAndProductIdOrderByCreatedAtDesc(user.getId(), Type.VIEW, productId)
                .filter(last -> last.getCreatedAt().isAfter(now.minus(VIEW_DEDUP)))
                .isPresent();
        if (recent) {
            return;
        }
        Product product = found.get();
        UserActivity a = new UserActivity();
        a.setUserId(user.getId());
        a.setType(Type.VIEW);
        a.setSource(Source.PRODUCT);
        a.setProductId(product.getId());
        a.setProductName(product.getProductName());
        a.setCategory(product.getCategory());
        a.setPrice(product.getPriceMin() != null ? product.getPriceMin() : product.getPriceMax());
        a.setCreatedAt(now);
        activities.save(a);
    }

    /** เปิดหน้าเปรียบเทียบ (frontend แจ้งมาเมื่อล็อกอิน) — ชุดเดิมภายใน 30 นาทีไม่บันทึกซ้ำ; สินค้าที่ไม่มีแล้วข้าม */
    @Transactional
    public void recordCompare(List<Integer> productIds) {
        User user = currentUser();
        List<Integer> ids = productIds.stream().filter(java.util.Objects::nonNull).distinct().toList();
        java.util.Map<Integer, Product> byId = products.findAllById(ids).stream()
                .collect(java.util.stream.Collectors.toMap(Product::getId, p -> p));
        List<Product> found = ids.stream().map(byId::get).filter(java.util.Objects::nonNull).toList();
        if (found.size() < 2) {
            return;
        }
        String compareIds = found.stream().map(p -> String.valueOf(p.getId())).collect(java.util.stream.Collectors.joining(","));
        Instant now = clock.instant();
        boolean recent = activities.findFirstByUserIdAndTypeOrderByCreatedAtDescIdDesc(user.getId(), Type.SEARCH)
                .filter(last -> last.getSource() == Source.COMPARE && compareIds.equals(last.getCompareIds()))
                .filter(last -> last.getCreatedAt().isAfter(now.minus(VIEW_DEDUP)))
                .isPresent();
        if (recent) {
            return;
        }
        List<String> categoriesOf = found.stream().map(Product::getCategory).distinct().toList();
        UserActivity a = new UserActivity();
        a.setUserId(user.getId());
        a.setType(Type.SEARCH);
        a.setSource(Source.COMPARE);
        a.setQueryText("เปรียบเทียบ " + found.size() + " รายการ");
        a.setProductName(found.stream().map(Product::getProductName).collect(java.util.stream.Collectors.joining(" / ")));
        // หมวดเดียวกันทั้งหมด = นับเข้ากราฟหมวดที่สนใจ; ต่างหมวด = ไม่นับ
        a.setCategory(categoriesOf.size() == 1 ? categoriesOf.get(0) : null);
        a.setCompareIds(compareIds);
        a.setCreatedAt(now);
        activities.save(a);
    }

    private void saveSearch(Long userId, Source source, String rawQuery, String category, BigDecimal min, BigDecimal max,
                            Long chatId) {
        String query = normalise(rawQuery);
        if (query.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        boolean duplicate = activities.findFirstByUserIdAndTypeOrderByCreatedAtDescIdDesc(userId, Type.SEARCH)
                .filter(last -> last.getCreatedAt().isAfter(now.minus(SEARCH_DEDUP)))
                .filter(last -> query.equalsIgnoreCase(last.getQueryText()))
                .filter(last -> Objects.equals(last.getChatId(), chatId))
                .isPresent();
        if (duplicate) {
            return;
        }
        UserActivity a = new UserActivity();
        a.setUserId(userId);
        a.setType(Type.SEARCH);
        a.setSource(source);
        a.setQueryText(query);
        a.setCategory(category);
        a.setBudgetMin(min);
        a.setBudgetMax(max);
        a.setPrice(budgetPoint(min, max));
        a.setChatId(chatId);
        a.setCreatedAt(now);
        activities.save(a);
    }

    /** ราคาตัวแทนของงบ: มีทั้งต่ำสุด/สูงสุด = ค่ากลาง, มีอย่างเดียว = ค่านั้น, ไม่มี = null */
    static BigDecimal budgetPoint(BigDecimal min, BigDecimal max) {
        if (min != null && max != null) {
            return min.add(max).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
        }
        return max != null ? max : min;
    }

    /** หมวดที่เจอมากสุดในผลค้นหา (เท่ากัน -> หมวดที่เจอก่อน) */
    static String majorityCategory(List<ProductResponse> found) {
        if (found == null || found.isEmpty()) {
            return null;
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        found.stream().limit(CATEGORY_SAMPLE).map(ProductResponse::getCategory)
                .filter(c -> c != null && !c.isBlank())
                .forEach(c -> counts.merge(c, 1L, Long::sum));
        String best = null;
        long bestCount = 0;
        for (Map.Entry<String, Long> e : counts.entrySet()) {
            if (e.getValue() > bestCount) {
                best = e.getKey();
                bestCount = e.getValue();
            }
        }
        return best;
    }

    static String normalise(String query) {
        String q = query == null ? "" : query.trim().replaceAll("\\s+", " ");
        return q.length() > MAX_QUERY_LENGTH ? q.substring(0, MAX_QUERY_LENGTH) : q;
    }

    // ===================== อ่าน =====================

    @Transactional(readOnly = true)
    public HistoryDtos.Day day(LocalDate date, String type) {
        Type filter = parseType(type);
        User user = currentUser();
        List<UserActivity> rows = between(user.getId(), date, date).stream()
                .filter(a -> filter == null || a.getType() == filter)
                .toList();
        return new HistoryDtos.Day(date, collapseChats(rows));
    }

    /** คำถามของแชทเดียวกันรวมเป็นรายการเดียว (ที่ตำแหน่ง/เวลาของคำถามแรกของวัน) */
    static List<HistoryDtos.Item> collapseChats(List<UserActivity> rows) {
        Map<Long, Integer> questions = new HashMap<>();
        rows.stream().map(UserActivity::getChatId).filter(Objects::nonNull).forEach(id -> questions.merge(id, 1, Integer::sum));
        Set<Long> shown = new HashSet<>();
        List<HistoryDtos.Item> items = new ArrayList<>();
        for (UserActivity a : rows) {
            if (a.getChatId() == null) {
                items.add(toItem(a, null));
            } else if (shown.add(a.getChatId())) {
                items.add(toItem(a, questions.get(a.getChatId())));
            }
        }
        return items;
    }

    /** แชท AI ที่บันทึกไว้ (อ่านอย่างเดียว) — แชทของคนอื่นตอบ 404 เหมือนไม่มี */
    @Transactional(readOnly = true)
    public HistoryDtos.Chat chat(Long chatId) {
        User user = currentUser();
        AiChat chat = chats.findByIdAndUserId(chatId, user.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "ไม่พบแชทนี้"));
        List<HistoryDtos.ChatMessage> messages = chatMessages.findByChatIdOrderByIdAsc(chat.getId()).stream()
                .map(m -> new HistoryDtos.ChatMessage(m.getRole() == AiChatMessage.Role.USER ? "user" : "bot",
                        m.getText(), productsOf(m), m.getCreatedAt()))
                .toList();
        return new HistoryDtos.Chat(chat.getId(), chat.getCreatedAt(), chat.getUpdatedAt(), messages);
    }

    private List<ProductResponse> productsOf(AiChatMessage m) {
        if (m.getProducts() == null || m.getProducts().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(m.getProducts(), PRODUCT_LIST);
        } catch (RuntimeException e) {
            log.warn("read chat message {} products failed: {}", m.getId(), e.toString());
            return List.of();
        }
    }

    /** วิเคราะห์ย้อนหลัง rangeDays วัน นับถึงวันที่ to (รวม to) */
    @Transactional(readOnly = true)
    public HistoryDtos.Summary summary(LocalDate to, int rangeDays) {
        if (rangeDays != 7 && rangeDays != 30) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "range ต้องเป็น 7 หรือ 30");
        }
        User user = currentUser();
        LocalDate from = to.minusDays(rangeDays - 1L);
        List<UserActivity> rows = between(user.getId(), from, to);
        // รวมตามหมวดในเมนูหน้า /category (เช่น หูฟัง + ลำโพง = "อุปกรณ์เครื่องเสียง")
        Map<String, CategoryService.MenuGroup> groups = categories.menuGroupsByProductCategory();
        Map<String, String> labels = new HashMap<>();
        groups.values().forEach(g -> labels.put(g.key(), g.label()));
        Function<String, String> labelOf = key -> labels.getOrDefault(key, key);
        List<String> groupKeys = rows.stream()
                .map(a -> a.getCategory() == null ? null : groups.containsKey(a.getCategory()) ? groups.get(a.getCategory()).key() : a.getCategory())
                .toList();

        List<HistoryDtos.Slice> categorySlices = ActivityAnalytics.categorySlices(groupKeys, labelOf);
        List<HistoryDtos.Slice> priceSlices = ActivityAnalytics.priceSlices(
                rows.stream().map(UserActivity::getPrice).toList());
        return new HistoryDtos.Summary(from, to, rangeDays,
                categorySlices.stream().mapToLong(HistoryDtos.Slice::count).sum(), categorySlices,
                priceSlices.stream().mapToLong(HistoryDtos.Slice::count).sum(), priceSlices);
    }

    /** วันในเดือนนั้นที่มีประวัติ (จุดในปฏิทิน) */
    @Transactional(readOnly = true)
    public List<LocalDate> activeDays(YearMonth month) {
        User user = currentUser();
        Instant from = month.atDay(1).atStartOfDay(ZONE).toInstant();
        Instant to = month.plusMonths(1).atDay(1).atStartOfDay(ZONE).toInstant();
        return activities.findActiveDates(user.getId(), from, to);
    }

    // ===================== ลบ =====================

    /**
     * ลบได้เฉพาะของตัวเอง — id ของคนอื่นตอบ 404 เหมือนไม่มีรายการนั้น
     * รายการที่มาจากแชท = ลบทั้งแชท (บทสนทนา + คำถามทุกข้อของแชทนั้น)
     */
    @Transactional
    public void delete(Long id) {
        Long userId = currentUser().getId();
        Long chatId = activities.findByIdAndUserId(id, userId).map(UserActivity::getChatId).orElse(null);
        int deleted = chatId != null ? chats.deleteOwned(chatId, userId) : activities.deleteOwned(id, userId);
        if (deleted == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "ไม่พบรายการนี้");
        }
    }

    @Transactional
    public int deleteAll() {
        Long userId = currentUser().getId();
        chats.deleteAllOwned(userId);
        return activities.deleteAllOwned(userId);
    }

    // ===================== ช่วย =====================

    private List<UserActivity> between(Long userId, LocalDate fromDay, LocalDate toDay) {
        Instant from = fromDay.atStartOfDay(ZONE).toInstant();
        Instant to = toDay.plusDays(1).atStartOfDay(ZONE).toInstant();
        return activities.findByUserIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(userId, from, to);
    }

    private static HistoryDtos.Item toItem(UserActivity a, Integer questionCount) {
        String title = a.getType() == Type.SEARCH ? a.getQueryText() : a.getProductName();
        boolean compare = a.getSource() == Source.COMPARE;
        List<Integer> compareIds = compare && a.getCompareIds() != null
                ? java.util.Arrays.stream(a.getCompareIds().split(",")).map(String::trim).filter(s -> s.matches("\\d+"))
                        .map(Integer::valueOf).toList()
                : null;
        return new HistoryDtos.Item(a.getId(), a.getType().name(), a.getSource().name(), title, a.getProductId(),
                a.getCategory(), TIME.format(a.getCreatedAt().atZone(ZONE)), a.getCreatedAt(), compareIds,
                compare ? a.getProductName() : null, a.getChatId(), a.getChatId() == null ? null : questionCount);
    }

    private static Type parseType(String type) {
        if (type == null || type.isBlank() || type.equalsIgnoreCase("all")) {
            return null;
        }
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "search" -> Type.SEARCH;
            case "view" -> Type.VIEW;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "type ต้องเป็น all, search หรือ view");
        };
    }

    private User currentUser() {
        return currentUserIfAny().orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
    }

    private Optional<User> currentUserIfAny() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof AnonymousAuthenticationToken) {
            return Optional.empty();
        }
        return users.findByUsername(auth.getName());
    }
}
