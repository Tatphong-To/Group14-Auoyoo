package com.itproject.backend.repository;

import com.itproject.backend.entity.Favorite;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FavoriteRepository extends JpaRepository<Favorite, Long> {

    List<Favorite> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Favorite> findByUserIdAndProductId(Long userId, Integer productId);

    boolean existsByUserIdAndProductId(Long userId, Integer productId);

    long deleteByUserIdAndProductId(Long userId, Integer productId);

    // ใช้สำหรับ AI recommend โหมด auto — หาหมวดหมู่ที่ user คนนี้เคยกดถูกใจไว้ (query เดียว ไม่วนลูปทีละหมวด)
    @Query("SELECT DISTINCT p.category FROM Favorite f JOIN Product p ON f.productId = p.id WHERE f.userId = :userId")
    List<String> findFavoritedCategories(@Param("userId") Long userId);
}
