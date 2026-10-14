package com.itproject.backend.service;

import com.itproject.backend.dto.CompareTableResponse;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.exception.InvalidRecommendationRequestException;
import com.itproject.backend.exception.ProductNotFoundException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * ตารางเปรียบเทียบสินค้า: ข้อมูลพื้นฐาน (ราคา/แบรนด์/หมวด/ร้าน) + สเปกที่แยกเป็นหัวข้อตามประเภทสินค้า (SpecFields)
 * ทุกค่ามาจาก DB — หาไม่เจอ = null (หน้าเว็บแสดง "ไม่มีข้อมูล")
 */
@Service
public class CompareService {

    /** หัวข้อ "ชื่อ : ค่า" นอกเหนือหัวข้อหลัก แสดงเมื่อมีอย่างน้อยเท่านี้ชิ้น (ชิ้นเดียวมี = เทียบไม่ได้ ไปอยู่ในรายละเอียดเพิ่มเติม) */
    private static final int EXTRA_MIN_PRODUCTS = 2;
    private static final int MAX_EXTRA_ROWS = 6;

    private static final Map<String, String> KIND_LABELS = Map.ofEntries(
            Map.entry(SpecFields.GPU, "การ์ดจอ"), Map.entry(SpecFields.CPU, "ซีพียู"), Map.entry(SpecFields.RAM, "แรม"),
            Map.entry(SpecFields.MAINBOARD, "เมนบอร์ด"), Map.entry(SpecFields.PSU, "พาวเวอร์ซัพพลาย"),
            Map.entry(SpecFields.STORAGE, "อุปกรณ์เก็บข้อมูล"), Map.entry(SpecFields.HARDWARE, "ฮาร์ดแวร์คอมพิวเตอร์"));

    private final ProductService productService;
    private final CategoryService categoryService;

    public CompareService(ProductService productService, CategoryService categoryService) {
        this.productService = productService;
        this.categoryService = categoryService;
    }

    /** ตัด id ซ้ำ/null (คงลำดับเดิม) แล้วตรวจจำนวน — "2,2,2" คือสินค้าชิ้นเดียว */
    public static List<Integer> normalizeIds(List<Integer> requested, int max) {
        List<Integer> ids = requested == null ? List.of() : requested.stream().filter(Objects::nonNull).distinct().toList();
        if (ids.isEmpty()) {
            throw new InvalidRecommendationRequestException("กรุณาเลือกสินค้าที่ต้องการเปรียบเทียบ");
        }
        if (ids.size() > max) {
            throw new InvalidRecommendationRequestException("เปรียบเทียบได้สูงสุด " + max + " ชิ้น");
        }
        return ids;
    }

    /** สินค้าตาม ids (ไม่พบบางชิ้น = 404 บอกรหัสที่ไม่พบ) */
    public List<ProductResponse> load(List<Integer> ids) {
        List<ProductResponse> products = productService.compareProducts(ids);
        if (products.size() < ids.size()) {
            Set<Integer> found = products.stream().map(ProductResponse::getId).collect(Collectors.toSet());
            String missing = ids.stream().filter(id -> !found.contains(id)).map(String::valueOf).collect(Collectors.joining(", "));
            throw new ProductNotFoundException("ไม่พบสินค้ารหัส " + missing + " กรุณาเลือกสินค้าที่ต้องการเปรียบเทียบใหม่");
        }
        return products;
    }

    public CompareTableResponse table(List<Integer> ids) {
        return build(load(ids));
    }

    /** สร้างตารางจากสินค้าที่โหลดแล้ว (ใช้ร่วมกับการวิเคราะห์ของ AI ให้เห็นข้อมูลชุดเดียวกับตาราง) */
    public CompareTableResponse build(List<ProductResponse> products) {
        Map<String, CategoryService.MenuGroup> menu = categoryService.menuGroupsByProductCategory();
        List<SpecFields.Result> specs = products.stream()
                .map(p -> SpecFields.of(p.getCategory(), p.getProductName(), p.getSpecification()))
                .toList();

        List<CompareTableResponse.Product> heads = new ArrayList<>();
        for (int i = 0; i < products.size(); i++) {
            ProductResponse p = products.get(i);
            CategoryService.MenuGroup group = menu.get(p.getCategory());
            String kind = specs.get(i).kind();
            heads.add(new CompareTableResponse.Product(p,
                    group != null ? group.label() : p.getCategory(),
                    group != null ? group.key() : p.getCategory(),
                    kind, KIND_LABELS.getOrDefault(kind, group != null ? group.label() : p.getCategory())));
        }

        List<CompareTableResponse.Row> rows = new ArrayList<>();
        rows.add(priceRow(products));
        rows.add(row("brand", "แบรนด์", "basic",
                products.stream().map(p -> BrandResolver.isKnown(p.getBrand()) ? p.getBrand() : "ไม่ระบุแบรนด์").toList(), List.of()));
        rows.add(row("category", "หมวดหมู่", "basic", heads.stream().map(CompareTableResponse.Product::categoryLabel).toList(), List.of()));
        rows.addAll(specRows(specs));
        rows.addAll(extraRows(specs));
        rows.add(row("source", "ร้านค้า", "basic", products.stream().map(ProductResponse::getSource).toList(), List.of()));

        boolean sameKind = specs.stream().map(SpecFields.Result::kind).distinct().count() <= 1;
        return new CompareTableResponse(heads, rows, sameKind, cheapest(products));
    }

    // ---- แถว ----

    private static CompareTableResponse.Row priceRow(List<ProductResponse> products) {
        List<String> values = products.stream().map(CompareService::priceText).toList();
        List<Double> numbers = products.stream().map(p -> p.getPriceMin() == null ? null : p.getPriceMin().doubleValue()).toList();
        return row("price", "ราคา", "basic", values, best(numbers, SpecFields.Better.LOWER));
    }

    /** หัวข้อสเปกตามลำดับของประเภทสินค้า (ต่างประเภท = รวมหัวข้อของทุกประเภท ตามลำดับที่พบ); แถวที่ไม่มีข้อมูลเลยตัดทิ้ง */
    private static List<CompareTableResponse.Row> specRows(List<SpecFields.Result> specs) {
        Map<String, String> labels = new LinkedHashMap<>();
        Map<String, SpecFields.Better> betters = new LinkedHashMap<>();
        for (SpecFields.Result r : specs) {
            for (SpecFields.Field f : r.fields()) {
                labels.putIfAbsent(f.key(), f.label());
                betters.putIfAbsent(f.key(), f.better());
            }
        }
        List<CompareTableResponse.Row> rows = new ArrayList<>();
        for (Map.Entry<String, String> e : labels.entrySet()) {
            List<String> values = new ArrayList<>();
            List<Double> numbers = new ArrayList<>();
            for (SpecFields.Result r : specs) {
                SpecFields.Field f = r.fields().stream().filter(x -> x.key().equals(e.getKey())).findFirst().orElse(null);
                values.add(f == null ? null : f.value());
                numbers.add(f == null ? null : f.number());
            }
            if (values.stream().allMatch(Objects::isNull)) {
                continue;
            }
            rows.add(row(e.getKey(), e.getValue(), "spec", values, best(numbers, betters.get(e.getKey()))));
        }
        return rows;
    }

    /** "ชื่อ : ค่า" ที่สเปกเขียนไว้ตรงกันอย่างน้อย 2 ชิ้น (เช่น "Battery", "Sensor") */
    private static List<CompareTableResponse.Row> extraRows(List<SpecFields.Result> specs) {
        Map<String, String> labels = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (SpecFields.Result r : specs) {
            r.extraPairs().stream().map(SpecFields.Pair::normKey).distinct().forEach(k -> counts.merge(k, 1, Integer::sum));
            r.extraPairs().forEach(p -> labels.putIfAbsent(p.normKey(), p.key()));
        }
        List<CompareTableResponse.Row> rows = new ArrayList<>();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            if (e.getValue() < EXTRA_MIN_PRODUCTS || rows.size() == MAX_EXTRA_ROWS) {
                continue;
            }
            List<String> values = specs.stream()
                    .map(r -> r.extraPairs().stream().filter(p -> p.normKey().equals(e.getKey())).map(SpecFields.Pair::value)
                            .map(CompareService::clip).findFirst().orElse(null))
                    .toList();
            rows.add(row("extra:" + e.getKey(), labels.get(e.getKey()), "extra", values, List.of()));
        }
        return rows;
    }

    /** index ของค่าที่ดีที่สุด — ต้องมีตัวเลขอย่างน้อย 2 ชิ้น และไม่เท่ากันหมด (เท่ากันหมด = ไม่มีใครดีกว่า) */
    static List<Integer> best(List<Double> numbers, SpecFields.Better better) {
        if (better == null || better == SpecFields.Better.NONE) {
            return List.of();
        }
        List<Double> present = numbers.stream().filter(Objects::nonNull).toList();
        if (present.size() < 2 || present.stream().distinct().count() == 1) {
            return List.of();
        }
        double target = better == SpecFields.Better.HIGHER
                ? present.stream().mapToDouble(Double::doubleValue).max().orElseThrow()
                : present.stream().mapToDouble(Double::doubleValue).min().orElseThrow();
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < numbers.size(); i++) {
            if (numbers.get(i) != null && numbers.get(i) == target) {
                out.add(i);
            }
        }
        return out;
    }

    private static List<Integer> cheapest(List<ProductResponse> products) {
        List<ProductResponse> priced = products.stream().filter(p -> p.getPriceMin() != null).toList();
        if (priced.size() < 2) {
            return List.of();
        }
        BigDecimal min = priced.stream().map(ProductResponse::getPriceMin).min(BigDecimal::compareTo).orElseThrow();
        // ราคาเท่ากันทุกชิ้น = ไม่มีชิ้นไหนถูกกว่า
        if (priced.stream().allMatch(p -> p.getPriceMin().compareTo(min) == 0)) {
            return List.of();
        }
        return priced.stream().filter(p -> p.getPriceMin().compareTo(min) == 0).map(ProductResponse::getId).toList();
    }

    // ---- ช่วย ----

    /** ฿14,800 หรือ ฿14,800 – ฿15,900 (ราคาต่างกันตามร้าน/รุ่นย่อย) */
    public static String priceText(ProductResponse p) {
        if (p.getPriceMin() == null && p.getPriceMax() == null) {
            return null;
        }
        if (p.getPriceMin() == null || p.getPriceMax() == null || p.getPriceMin().compareTo(p.getPriceMax()) == 0) {
            return baht(p.getPriceMin() != null ? p.getPriceMin() : p.getPriceMax());
        }
        return baht(p.getPriceMin()) + " – " + baht(p.getPriceMax());
    }

    static String baht(BigDecimal v) {
        DecimalFormat f = new DecimalFormat("#,##0.##", DecimalFormatSymbols.getInstance(Locale.ROOT));
        return "฿" + f.format(v);
    }

    private static String clip(String s) {
        if (s == null) {
            return null;
        }
        String v = s.trim().replaceAll("\\s+", " ");
        return v.length() <= 60 ? v : v.substring(0, 59).trim() + "…";
    }

    private static CompareTableResponse.Row row(String key, String label, String group, List<String> values, List<Integer> best) {
        return new CompareTableResponse.Row(key, label, group, values, best);
    }
}
