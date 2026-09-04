package com.itproject.backend.repository;

import com.itproject.backend.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.List;

public interface ProductRepository extends JpaRepository<Product, Integer> {

    @Query("SELECT p FROM Product p WHERE " +
           "(:category IS NULL OR p.category = :category) AND " +
           "(:brand IS NULL OR p.brand = :brand) AND " +
           "(:minPrice IS NULL OR p.priceMin >= :minPrice) AND " +
           "(:maxPrice IS NULL OR p.priceMax <= :maxPrice)")
    Page<Product> filterProducts(
            @Param("category") String category,
            @Param("brand") String brand,
            @Param("minPrice") BigDecimal minPrice,
            @Param("maxPrice") BigDecimal maxPrice,
            Pageable pageable);

    @Query("SELECT p FROM Product p WHERE " +
           "LOWER(p.productName) LIKE LOWER(CONCAT('%', :keyword, '%'))")
    Page<Product> searchByKeyword(@Param("keyword") String keyword, Pageable pageable);

    @Query("SELECT p.category AS category, COUNT(p) AS count FROM Product p GROUP BY p.category ORDER BY p.category")
    List<CategoryCount> countByCategory();

    @Query("SELECT DISTINCT p.brand FROM Product p WHERE p.category = :category AND p.brand IS NOT NULL ORDER BY p.brand")
    List<String> findDistinctBrandsByCategory(@Param("category") String category);

    List<Product> findByIdIn(List<Integer> ids);

    interface CategoryCount {
        String getCategory();
        Long getCount();
    }
}