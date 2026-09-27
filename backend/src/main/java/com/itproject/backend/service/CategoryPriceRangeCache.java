package com.itproject.backend.service;

import com.itproject.backend.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * เก็บเกณฑ์ราคา "ประหยัด" (P30) และ "พรีเมียม" (P70) ต่อ categoryKey ไว้ใน memory
 * ราคาแต่ละหมวดต่างกันมาก (มัธยฐานแผ่นรองเมาส์ ~180 บาท vs โน้ตบุ๊ค ~37,000 บาท) จึงใช้ตัวเลขคงที่ตัวเดียวทุกหมวดไม่ได้
 * โหลดครั้งแรกตอนมีคนใช้ (ไม่ใช่ตอน startup — แอปสตาร์ทได้แม้ DB ยังไม่พร้อม) แล้วใช้ซ้ำจนครบ TTL ไม่ query ทุกครั้งที่ parse
 */
@Component
public class CategoryPriceRangeCache {

    private static final Logger log = LoggerFactory.getLogger(CategoryPriceRangeCache.class);

    // ข้อมูลสินค้ามาจาก scraper เปลี่ยนไม่บ่อย รีเฟรชชั่วโมงละครั้งพอ
    private static final Duration TTL = Duration.ofHours(1);

    /** budgetMax = เพดานราคากลุ่มประหยัด, premiumMin = ราคาขั้นต่ำกลุ่มพรีเมียม (ปัดเป็นบาทเต็ม) */
    public record PriceBounds(BigDecimal budgetMax, BigDecimal premiumMin) {
    }

    private record Snapshot(Map<String, PriceBounds> byCategoryKey, Instant loadedAt) {
    }

    private final ProductRepository productRepository;
    private volatile Snapshot snapshot;

    public CategoryPriceRangeCache(ProductRepository productRepository) {
        this.productRepository = productRepository;
    }

    public Optional<PriceBounds> boundsFor(String categoryKey) {
        if (categoryKey == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(current().byCategoryKey().get(categoryKey));
    }

    private Snapshot current() {
        Snapshot s = snapshot;
        if (s != null && s.loadedAt().plus(TTL).isAfter(Instant.now())) {
            return s;
        }
        return reload();
    }

    private synchronized Snapshot reload() {
        Snapshot s = snapshot;
        if (s != null && s.loadedAt().plus(TTL).isAfter(Instant.now())) {
            return s; // thread อื่นโหลดเสร็จไปแล้วระหว่างรอ lock
        }
        try {
            Map<String, PriceBounds> map = new HashMap<>();
            for (ProductRepository.CategoryPricePercentiles row : productRepository.findPricePercentilesByCategoryKey()) {
                if (row.getBudgetMax() != null && row.getPremiumMin() != null) {
                    map.put(row.getCategoryKey(), new PriceBounds(toBaht(row.getBudgetMax()), toBaht(row.getPremiumMin())));
                }
            }
            snapshot = new Snapshot(Map.copyOf(map), Instant.now());
            return snapshot;
        } catch (RuntimeException e) {
            // โหลดไม่ได้ -> ใช้ค่าเก่าถ้ามี ไม่งั้นไม่มีเกณฑ์ (คำเชิงคุณภาพจะมีผลแค่การเรียงลำดับ) และลองใหม่ครั้งหน้า
            log.warn("โหลดเกณฑ์ราคาต่อหมวดไม่สำเร็จ: {}", e.getMessage());
            return s != null ? s : new Snapshot(Map.of(), Instant.EPOCH);
        }
    }

    private static BigDecimal toBaht(Double value) {
        return BigDecimal.valueOf(value).setScale(0, RoundingMode.HALF_UP);
    }
}
