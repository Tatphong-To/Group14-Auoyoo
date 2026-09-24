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

    @Query("SELECT DISTINCT p.brand FROM Product p WHERE p.category = :category AND p.brand IS NOT NULL ORDER BY p.brand")
    List<String> findDistinctBrandsByCategory(@Param("category") String category);

    // ใช้สำหรับ AI recommend query parser — จับแบรนด์จากข้อความได้แม้ไม่ match หมวดหมู่ (ไม่ scope ตาม category)
    @Query("SELECT DISTINCT p.brand FROM Product p WHERE p.brand IS NOT NULL ORDER BY p.brand")
    List<String> findAllDistinctBrands();

    @Query("SELECT p.brand AS brand, COUNT(p) AS count FROM Product p " +
           "WHERE p.category IN :categories AND p.brand IS NOT NULL " +
           "GROUP BY p.brand ORDER BY p.brand")
    List<BrandCount> countBrandsByCategories(@Param("categories") List<String> categories);

    List<Product> findByIdIn(List<Integer> ids);

    // ใช้สำหรับ AI recommend โหมด auto (user ที่มี favorite) — ดึงสินค้าจากหลายหมวดพร้อมกันใน query เดียว
    @Query("SELECT p FROM Product p WHERE p.category IN :categories AND p.id NOT IN :excludeIds ORDER BY p.createdAt DESC")
    List<Product> findByCategoryInAndIdNotIn(@Param("categories") List<String> categories,
                                              @Param("excludeIds") List<Integer> excludeIds,
                                              Pageable pageable);

    // ใช้สำหรับ AI recommend โหมด auto (fallback ตอนไม่ login/ไม่มี favorite) — สินค้าใหม่ล่าสุด
    @Query("SELECT p FROM Product p ORDER BY p.createdAt DESC")
    List<Product> findAllByOrderByCreatedAtDesc(Pageable pageable);

    interface CategoryCount {
        String getCategory();
        Long getCount();
    }

    interface BrandCount {
        String getBrand();
        Long getCount();
    }
}