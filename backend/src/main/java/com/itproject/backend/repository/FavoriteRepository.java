package com.itproject.backend.repository;

import com.itproject.backend.entity.Favorite;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FavoriteRepository extends JpaRepository<Favorite, Long> {

    List<Favorite> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<Favorite> findByUserIdAndProductId(Long userId, Integer productId);

    boolean existsByUserIdAndProductId(Long userId, Integer productId);

    long deleteByUserIdAndProductId(Long userId, Integer productId);
}
