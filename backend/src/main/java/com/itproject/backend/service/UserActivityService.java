package com.itproject.backend.service;

import com.itproject.backend.dto.HistoryDtos;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.dto.RecommendationCriteria;
import com.itproject.backend.dto.RecommendationResponse;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.entity.UserActivity;
import com.itproject.backend.entity.UserActivity.Source;
import com.itproject.backend.entity.UserActivity.Type;
import com.itproject.backend.llm.RecommendationQueryParser;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * ประวัติการค้นหา/เข้าชม (หน้า /history) — บันทึกเฉพาะผู้ที่ล็อกอิน และทุกการอ่าน/ลบผูกกับผู้ใช้ปัจจุบันเสมอ
 * แบ่งวันตามเวลาไทย (Asia/Bangkok)
 *
 * การบันทึก:
 *  - ค้นหาผ่าน AI (ช่องค้นหา navbar / แชทแนะนำ): หมวด + งบจาก criteria ที่ AI ใช้ค้นจริง
 *  - ค้นหาหน้าหมวดหมู่: แยกหมวด/งบจากคำค้นด้วย parser เดียวกับ AI ถ้าไม่ได้หมวดใช้หมวดที่เจอมากสุดในผลค้นหา 20 ชิ้นแรก
 *  - เข้าชมหน้าสินค้า: ชื่อ/หมวด/ราคา ณ ตอนนั้น
 *  - กันซ้ำ: คำค้นเดิมภายใน 1 นาที / สินค้าเดิมภายใน 30 นาที บันทึกครั้งเดียว
 */
@Service
public class UserActivityService {

    public static final ZoneId ZONE = ZoneId.of("Asia/Bangkok");
    static final Duration SEARCH_DEDUP = Duration.ofMinutes(1);
    static final Duration VIEW_DEDUP = Duration.ofMinutes(30);
    static final int CATEGORY_SAMPLE = 20;
    static final int MAX_QUERY_LENGTH = 500;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final Logger log = LoggerFactory.getLogger(UserActivityService.class);

    private final UserActivityRepository activities;
    private final UserRepository users;
    private final ProductRepository products;
    private final ProductService productService;
    private final CategoryService categories;
    private final RecommendationQueryParser queryParser;
    private final Clock clock;

    @Autowired
    public UserActivityService(UserActivityRepository activities, UserRepository users, ProductRepository products,
                               ProductService productService, CategoryService categories,
                               RecommendationQueryParser queryParser) {
        this(activities, users, products, productService, categories, queryParser, Clock.systemUTC());
    }

    UserActivityService(UserActivityRepository activities, UserRepository users, ProductRepository products,
                        ProductService productService, CategoryService categories,
                        RecommendationQueryParser queryParser, Clock clock) {
        this.activities = activities;
        this.users = users;
        this.products = products;
        this.productService = productService;
        this.categories = categories;
        this.queryParser = queryParser;
        this.clock = clock;
    }

    // ===================== บันทึก =====================

    /** หลังตอบคำถาม AI แล้ว — ไม่ได้ล็อกอินไม่บันทึก, บันทึกพลาดก็ไม่กระทบผลค้นหา */
    @Transactional
    public void recordAiSearch(String message, RecommendationResponse response) {
        try {
            currentUserIfAny().ifPresent(user -> {
                RecommendationCriteria criteria = response == null ? null : response.getCriteria();
                String category = criteria != null && criteria.category() != null ? criteria.category()
                        : majorityCategory(response == null ? null : response.getProducts());
                saveSearch(user.getId(), Source.AI, message, category,
                        criteria == null ? null : criteria.minPrice(), criteria == null ? null : criteria.maxPrice());
            });
        } catch (RuntimeException e) {
            log.warn("record AI search failed: {}", e.toString());
        }
    }

    /** ค้นหาจากหน้าหมวดหมู่ (frontend แจ้งมาตอนกดค้นหา) */
    @Transactional
    public void recordCategorySearch(String query) {
        User user = currentUser();
        RecommendationQueryParser.ParsedQuery parsed = queryParser.parse(query);
        String category = parsed.category() != null ? parsed.category()
                : majorityCategory(productService.getProducts(null, null, null, null, query.trim(),
                        PageRequest.of(0, CATEGORY_SAMPLE)).getContent());
        saveSearch(user.getId(), Source.CATEGORY, query, category, parsed.minPrice(), parsed.maxPrice());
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

    private void saveSearch(Long userId, Source source, String rawQuery, String category, BigDecimal min, BigDecimal max) {
        String query = normalise(rawQuery);
        if (query.isEmpty()) {
            return;
        }
        Instant now = clock.instant();
        boolean duplicate = activities.findFirstByUserIdAndTypeOrderByCreatedAtDescIdDesc(userId, Type.SEARCH)
                .filter(last -> last.getCreatedAt().isAfter(now.minus(SEARCH_DEDUP)))
                .filter(last -> query.equalsIgnoreCase(last.getQueryText()))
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
        List<HistoryDtos.Item> items = between(user.getId(), date, date).stream()
                .filter(a -> filter == null || a.getType() == filter)
                .map(UserActivityService::toItem)
                .toList();
        return new HistoryDtos.Day(date, items);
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

    /** ลบได้เฉพาะของตัวเอง — id ของคนอื่นตอบ 404 เหมือนไม่มีรายการนั้น */
    @Transactional
    public void delete(Long id) {
        if (activities.deleteOwned(id, currentUser().getId()) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "ไม่พบรายการนี้");
        }
    }

    @Transactional
    public int deleteAll() {
        return activities.deleteAllOwned(currentUser().getId());
    }

    // ===================== ช่วย =====================

    private List<UserActivity> between(Long userId, LocalDate fromDay, LocalDate toDay) {
        Instant from = fromDay.atStartOfDay(ZONE).toInstant();
        Instant to = toDay.plusDays(1).atStartOfDay(ZONE).toInstant();
        return activities.findByUserIdAndCreatedAtGreaterThanEqualAndCreatedAtLessThanOrderByCreatedAtAscIdAsc(userId, from, to);
    }

    private static HistoryDtos.Item toItem(UserActivity a) {
        String title = a.getType() == Type.SEARCH ? a.getQueryText() : a.getProductName();
        boolean compare = a.getSource() == Source.COMPARE;
        List<Integer> compareIds = compare && a.getCompareIds() != null
                ? java.util.Arrays.stream(a.getCompareIds().split(",")).map(String::trim).filter(s -> s.matches("\\d+"))
                        .map(Integer::valueOf).toList()
                : null;
        return new HistoryDtos.Item(a.getId(), a.getType().name(), a.getSource().name(), title, a.getProductId(),
                a.getCategory(), TIME.format(a.getCreatedAt().atZone(ZONE)), a.getCreatedAt(), compareIds,
                compare ? a.getProductName() : null);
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
