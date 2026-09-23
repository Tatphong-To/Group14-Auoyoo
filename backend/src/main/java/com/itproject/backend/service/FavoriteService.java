package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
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
    public List<ProductResponse> getFavorites() {
        Long userId = currentUserId();
        List<Favorite> favorites = favoriteRepository.findByUserIdOrderByCreatedAtDesc(userId);
        return toOrderedResponses(favorites);
    }

    /** เพิ่มสินค้าเข้ารายการโปรด (idempotent) แล้วคืนรายการล่าสุดทั้งหมด */
    @Transactional
    public List<ProductResponse> addFavorite(Integer productId) {
        Long userId = currentUserId();
        if (!productRepository.existsById(productId)) {
            throw new ProductNotFoundException(productId);
        }
        if (!favoriteRepository.existsByUserIdAndProductId(userId, productId)) {
            favoriteRepository.save(new Favorite(userId, productId));
        }
        return toOrderedResponses(favoriteRepository.findByUserIdOrderByCreatedAtDesc(userId));
    }

    /** เอาสินค้าออกจากรายการโปรด (idempotent) แล้วคืนรายการล่าสุดทั้งหมด */
    @Transactional
    public List<ProductResponse> removeFavorite(Integer productId) {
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
    private List<ProductResponse> toOrderedResponses(List<Favorite> favorites) {
        if (favorites.isEmpty()) {
            return List.of();
        }
        List<Integer> ids = favorites.stream().map(Favorite::getProductId).toList();
        Map<Integer, Product> byId = new LinkedHashMap<>();
        for (Product p : productRepository.findByIdIn(ids)) {
            byId.put(p.getId(), p);
        }
        List<ProductResponse> result = new ArrayList<>(favorites.size());
        for (Favorite fav : favorites) {
            Product p = byId.get(fav.getProductId());
            if (p != null) { // สินค้าอาจถูกลบไปแล้วระหว่างทาง — ข้ามไป
                result.add(toResponse(p));
            }
        }
        return result;
    }

    private ProductResponse toResponse(Product p) {
        return new ProductResponse(
                p.getId(), p.getCategory(), p.getBrand(), p.getProductName(),
                p.getSpecification(), p.getPriceMin(), p.getPriceMax(),
                p.getUrl(), p.getImage(), p.getSource()
        );
    }
}
