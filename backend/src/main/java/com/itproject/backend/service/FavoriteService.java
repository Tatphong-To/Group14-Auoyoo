package com.itproject.backend.service;

import com.itproject.backend.dto.FavoriteProductResponse;
import com.itproject.backend.entity.Favorite;
import com.itproject.backend.entity.Product;
import com.itproject.backend.entity.User;
import com.itproject.backend.exception.ProductNotFoundException;
import com.itproject.backend.repository.FavoriteRepository;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.repository.UserRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class FavoriteService {

    private final FavoriteRepository favoriteRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;

    public FavoriteService(FavoriteRepository favoriteRepository,
                            ProductRepository productRepository,
                            UserRepository userRepository) {
        this.favoriteRepository = favoriteRepository;
        this.productRepository = productRepository;
        this.userRepository = userRepository;
    }

    /** รายการโปรดของ user ปัจจุบัน เรียงใหม่ล่าสุดก่อน */
    @Transactional(readOnly = true)
    public List<FavoriteProductResponse> getFavorites() {
        Long userId = currentUserId();
        List<Favorite> favorites = favoriteRepository.findByUserIdOrderByCreatedAtDesc(userId);
        return toOrderedResponses(favorites);
    }

    /** เพิ่มสินค้าเข้ารายการโปรด (idempotent) แล้วคืนรายการล่าสุดทั้งหมด */
    @Transactional
    public List<FavoriteProductResponse> addFavorite(Integer productId) {
        return addFavorite(productId, null);
    }

    /** savedAt = เวลาบันทึกเดิม (เลิกทำหลังลบ) — เวลาในอนาคตไม่รับ ใช้ตอนนี้แทน */
    @Transactional
    public List<FavoriteProductResponse> addFavorite(Integer productId, Instant savedAt) {
        Long userId = currentUserId();
        if (!productRepository.existsById(productId)) {
            throw new ProductNotFoundException(productId);
        }
        if (!favoriteRepository.existsByUserIdAndProductId(userId, productId)) {
            Favorite favorite = new Favorite(userId, productId);
            if (savedAt != null && savedAt.isBefore(Instant.now())) {
                favorite.setCreatedAt(LocalDateTime.ofInstant(savedAt, ZoneId.systemDefault()));
            }
            favoriteRepository.save(favorite);
        }
        return toOrderedResponses(favoriteRepository.findByUserIdOrderByCreatedAtDesc(userId));
    }

    /** เอาสินค้าออกจากรายการโปรด (idempotent) แล้วคืนรายการล่าสุดทั้งหมด */
    @Transactional
    public List<FavoriteProductResponse> removeFavorite(Integer productId) {
        Long userId = currentUserId();
        favoriteRepository.deleteByUserIdAndProductId(userId, productId);
        return toOrderedResponses(favoriteRepository.findByUserIdOrderByCreatedAtDesc(userId));
    }

    // ---- helpers ----

    private Long currentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated()) {
            throw new UsernameNotFoundException("Not authenticated");
        }
        String username = auth.getName();
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found: " + username));
        return user.getId();
    }

    /**
     * แปลง favorite -> ProductResponse โดยคงลำดับของ favorites ไว้
     * (findByIdIn ไม่การันตีลำดับ จึง map ผ่าน id ก่อนแล้วค่อยเรียงตาม favorites)
     */
    private List<FavoriteProductResponse> toOrderedResponses(List<Favorite> favorites) {
        if (favorites.isEmpty()) {
            return List.of();
        }
        List<Integer> ids = favorites.stream().map(Favorite::getProductId).toList();
        Map<Integer, Product> byId = new LinkedHashMap<>();
        for (Product p : productRepository.findByIdIn(ids)) {
            byId.put(p.getId(), p);
        }
        List<FavoriteProductResponse> result = new ArrayList<>(favorites.size());
        for (Favorite fav : favorites) {
            Product p = byId.get(fav.getProductId());
            if (p != null) { // สินค้าอาจถูกลบไปแล้วระหว่างทาง — ข้ามไป
                Instant savedAt = fav.getCreatedAt() == null ? null : fav.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant();
                result.add(FavoriteProductResponse.from(p, savedAt,
                        SpecHighlights.of(p.getCategory(), p.getProductName(), p.getSpecification(), p.shownBrand())));
            }
        }
        return result;
    }

}
