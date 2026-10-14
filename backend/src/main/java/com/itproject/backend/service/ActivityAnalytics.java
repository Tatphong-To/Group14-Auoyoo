package com.itproject.backend.service;

import com.itproject.backend.dto.HistoryDtos.Slice;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * คำนวณกราฟวงแหวนของหน้า /history (ไม่แตะ DB — เทสต์ได้ตรง ๆ)
 *  - เปอร์เซ็นต์เป็นจำนวนเต็มรวมได้ 100 พอดี (largest remainder: ปัดลงก่อน แล้วแจกเศษให้ชิ้นที่เศษมากสุด)
 *  - หมวดหมู่: เรียงมาก -> น้อย แสดง 4 หมวดแรก ที่เหลือรวมเป็น "อื่น ๆ"
 *  - ช่วงราคา: นับขอบบนเข้าช่วงล่าง ("งบไม่เกิน 20,000" อยู่ช่วง 10,000–20,000)
 */
public final class ActivityAnalytics {

    public static final int MAX_CATEGORIES = 4;
    public static final String OTHER_KEY = "OTHER";
    public static final String OTHER_LABEL = "อื่น ๆ";

    public record PriceRange(String key, String label, BigDecimal upTo) {
    }

    /** upTo = ขอบบน (รวม) ของช่วง; null = ไม่มีขอบบน */
    public static final List<PriceRange> PRICE_RANGES = List.of(
            new PriceRange("UNDER_10K", "ต่ำกว่า 10,000", new BigDecimal("10000")),
            new PriceRange("10K_20K", "10,000–20,000", new BigDecimal("20000")),
            new PriceRange("20K_40K", "20,000–40,000", new BigDecimal("40000")),
            new PriceRange("OVER_40K", "มากกว่า 40,000", null));

    private ActivityAnalytics() {
    }

    /** หมวดหมู่ -> ชิ้นของกราฟ (label จาก labelOf เช่น "โน้ตบุ๊ค") */
    public static List<Slice> categorySlices(List<String> categories, Function<String, String> labelOf) {
        Map<String, Long> counts = new LinkedHashMap<>();
        categories.stream().filter(c -> c != null && !c.isBlank())
                .forEach(c -> counts.merge(c, 1L, Long::sum));
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                .thenComparing(e -> labelOf.apply(e.getKey())));

        List<String> keys = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Long> values = new ArrayList<>();
        long other = 0;
        for (int i = 0; i < sorted.size(); i++) {
            Map.Entry<String, Long> e = sorted.get(i);
            if (i < MAX_CATEGORIES) {
                keys.add(e.getKey());
                labels.add(labelOf.apply(e.getKey()));
                values.add(e.getValue());
            } else {
                other += e.getValue();
            }
        }
        if (other > 0) {
            keys.add(OTHER_KEY);
            labels.add(OTHER_LABEL);
            values.add(other);
        }
        return slices(keys, labels, values);
    }

    /** ราคา -> ชิ้นของกราฟ เฉพาะช่วงที่มีข้อมูล เรียงจากถูกไปแพง */
    public static List<Slice> priceSlices(List<BigDecimal> prices) {
        long[] counts = new long[PRICE_RANGES.size()];
        prices.stream().filter(p -> p != null && p.signum() > 0)
                .forEach(p -> counts[rangeIndex(p)]++);
        List<String> keys = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        List<Long> values = new ArrayList<>();
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] > 0) {
                keys.add(PRICE_RANGES.get(i).key());
                labels.add(PRICE_RANGES.get(i).label());
                values.add(counts[i]);
            }
        }
        return slices(keys, labels, values);
    }

    static int rangeIndex(BigDecimal price) {
        for (int i = 0; i < PRICE_RANGES.size(); i++) {
            BigDecimal upTo = PRICE_RANGES.get(i).upTo();
            if (upTo == null || price.compareTo(upTo) <= 0) {
                return i;
            }
        }
        return PRICE_RANGES.size() - 1;
    }

    /** เปอร์เซ็นต์จำนวนเต็มรวม 100 พอดี (ว่าง = รายการว่าง) */
    public static int[] percentages(List<Long> values) {
        long total = values.stream().mapToLong(Long::longValue).sum();
        int[] result = new int[values.size()];
        if (total == 0) {
            return result;
        }
        long[] remainders = new long[values.size()];
        int assigned = 0;
        for (int i = 0; i < values.size(); i++) {
            long scaled = values.get(i) * 100;
            result[i] = (int) (scaled / total);
            remainders[i] = scaled % total;
            assigned += result[i];
        }
        // แจกที่เหลือให้ชิ้นที่เศษมากสุดก่อน (เศษเท่ากัน -> ชิ้นที่มาก่อน)
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            order.add(i);
        }
        order.sort(Comparator.<Integer>comparingLong(i -> remainders[i]).reversed().thenComparing(i -> i));
        for (int k = 0; k < 100 - assigned; k++) {
            result[order.get(k % order.size())]++;
        }
        return result;
    }

    private static List<Slice> slices(List<String> keys, List<String> labels, List<Long> values) {
        int[] percents = percentages(values);
        List<Slice> out = new ArrayList<>();
        for (int i = 0; i < keys.size(); i++) {
            out.add(new Slice(keys.get(i), labels.get(i), values.get(i), percents[i]));
        }
        return out;
    }
}
