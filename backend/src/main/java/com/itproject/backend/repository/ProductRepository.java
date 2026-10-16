package com.itproject.backend.repository;

import com.itproject.backend.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Integer>,
        JpaSpecificationExecutor<Product> {   // เพิ่มบรรทัดนี้ — เปิดใช้ findAll(spec, pageable)

    @Query("SELECT p FROM Product p WHERE " +
           "LOWER(p.productName) LIKE LOWER(CONCAT('%', :keyword, '%'))")
    Page<Product> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);

    @Query("SELECT p.category AS category, COUNT(p) AS count FROM Product p GROUP BY p.category ORDER BY p.category")
    List<CategoryCount> countByCategory();

    // แบรนด์ = display_brand (ร้านระบุ > หาจากชื่อสินค้า, migration 014); ยังไม่ backfill (NULL) ใช้ brand เดิม
    @Query("SELECT DISTINCT COALESCE(p.displayBrand, p.brand) FROM Product p WHERE p.category = :category "
           + "AND COALESCE(p.displayBrand, p.brand) IS NOT NULL ORDER BY COALESCE(p.displayBrand, p.brand)")
    List<String> findDistinctBrandsByCategory(@Param("category") String category);

    // ใช้สำหรับ AI recommend query parser — จับแบรนด์จากข้อความได้แม้ไม่ match หมวดหมู่ (ไม่ scope ตาม category)
    @Query("SELECT DISTINCT COALESCE(p.displayBrand, p.brand) FROM Product p "
           + "WHERE COALESCE(p.displayBrand, p.brand) IS NOT NULL ORDER BY COALESCE(p.displayBrand, p.brand)")
    List<String> findAllDistinctBrands();

    @Query("SELECT COALESCE(p.displayBrand, p.brand) AS brand, COUNT(p) AS count FROM Product p " +
           "WHERE p.category IN :categories AND COALESCE(p.displayBrand, p.brand) IS NOT NULL " +
           "GROUP BY COALESCE(p.displayBrand, p.brand) ORDER BY COALESCE(p.displayBrand, p.brand)")
    List<BrandCount> countBrandsByCategories(@Param("categories") List<String> categories);

    List<Product> findByIdIn(List<Integer> ids);

    /** ราคาต่ำสุด (price_min) / สูงสุด (price_max ถ้าไม่มีใช้ price_min) ของทุกสินค้า — ตรงกับคอลัมน์ที่ใช้กรอง min/max */
    @Query("SELECT MIN(p.priceMin) AS minPrice, COALESCE(MAX(p.priceMax), MAX(p.priceMin)) AS maxPrice FROM Product p")
    PriceBounds findPriceBounds();

    @Query("SELECT MIN(p.priceMin) AS minPrice, COALESCE(MAX(p.priceMax), MAX(p.priceMin)) AS maxPrice FROM Product p "
           + "WHERE p.category IN :categories")
    PriceBounds findPriceBoundsByCategories(@Param("categories") List<String> categories);

    interface PriceBounds {
        java.math.BigDecimal getMinPrice();
        java.math.BigDecimal getMaxPrice();
    }

    /** sitemap.xml: ทุกสินค้า (id + วันที่ดึงราคา) โหลดแค่ 2 คอลัมน์ */
    @Query("SELECT p.id AS id, p.scrapeDatetime AS scrapedAt FROM Product p ORDER BY p.id")
    List<SitemapEntry> findSitemapEntries();

    interface SitemapEntry {
        Integer getId();
        java.time.LocalDateTime getScrapedAt();
    }

    // ใช้สำหรับ AI recommend โหมด auto (user ที่มี favorite) — ดึงสินค้าจากหลายหมวดพร้อมกันใน query เดียว
    // เฉพาะสินค้าที่มีราคา (ไม่แนะนำของที่ร้านขึ้น N/A / หมดชั่วคราว) และไม่ได้ถูก exclude (migrations/006)
    @Query("SELECT p FROM Product p WHERE p.category IN :categories AND p.id NOT IN :excludeIds "
           + "AND p.priceMin IS NOT NULL AND p.priceMax IS NOT NULL AND p.excludeFromRecommend = false "
           + "ORDER BY p.createdAt DESC")
    List<Product> findPricedByCategoryInAndIdNotIn(@Param("categories") List<String> categories,
                                                   @Param("excludeIds") List<Integer> excludeIds,
                                                   Pageable pageable);

    // ใช้สำหรับ AI recommend: แบรนด์ที่ผู้ใช้ขอไม่มีสินค้าในหมวดนั้นเลย -> บอกว่ามีในหมวดไหนแทน (เฉพาะสินค้าที่แนะนำได้)
    @Query("SELECT DISTINCT p.category FROM Product p WHERE COALESCE(p.displayBrand, p.brand) = :brand "
           + "AND p.priceMin IS NOT NULL AND p.priceMax IS NOT NULL AND p.excludeFromRecommend = false ORDER BY p.category")
    List<String> findRecommendableCategoriesByBrand(@Param("brand") String brand);

    // ใช้สำหรับ AI recommend โหมด auto (fallback ตอนไม่ login/ไม่มี favorite) — สินค้าใหม่ล่าสุดที่มีราคา
    @Query("SELECT p FROM Product p WHERE p.priceMin IS NOT NULL AND p.priceMax IS NOT NULL "
           + "AND p.excludeFromRecommend = false ORDER BY p.createdAt DESC")
    List<Product> findPricedNewestFirst(Pageable pageable);

    /**
     * ใช้สำหรับ AI recommend (คำบอกราคาเชิงคุณภาพ) — P30/P70 ของราคาต่อ categoryKey ใน category_group
     * คำนวณรวมทุกหมวดย่อยของ key ที่มีหลายค่า (เช่น "Computer Set,Computer / PC") เพราะ percentile รวมกันทีหลังไม่ได้
     * budgetMax ใช้ price_max และ premiumMin ใช้ price_min ให้ตรงกับคอลัมน์ที่ ProductService ใช้กรอง maxPrice/minPrice
     * ไม่นับสินค้าที่ถูก exclude จากการแนะนำ (เช่น LED Wall ราคาหลักแสน) ไม่ให้ดันเกณฑ์ "พรีเมียม" ของหมวดขึ้นไป
     */
    @Query(value = """
            SELECT cg.category_key AS "categoryKey",
                   percentile_cont(0.3) WITHIN GROUP (ORDER BY p.price_max) AS "budgetMax",
                   percentile_cont(0.7) WITHIN GROUP (ORDER BY p.price_min) AS "premiumMin"
            FROM (SELECT DISTINCT category_key FROM category_group
                  WHERE category_key IS NOT NULL AND category_key <> '') cg
            CROSS JOIN LATERAL unnest(string_to_array(cg.category_key, ',')) AS k(part)
            JOIN products p ON p.category = trim(k.part) AND NOT p.exclude_from_recommend
            GROUP BY cg.category_key
            """, nativeQuery = true)
    List<CategoryPricePercentiles> findPricePercentilesByCategoryKey();

    interface CategoryPricePercentiles {
        String getCategoryKey();
        Double getBudgetMax();
        Double getPremiumMin();
    }

    interface CategoryCount {
        String getCategory();
        Long getCount();
    }

    interface BrandCount {
        String getBrand();
        Long getCount();
    }
}