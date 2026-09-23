package com.itproject.backend.controller;

import com.itproject.backend.dto.FavoriteRequest;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.service.FavoriteService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * รายการโปรดของผู้ใช้ที่ล็อกอิน — ทุก endpoint ต้องมี JWT ที่ถูกต้อง
 * (SecurityConfig: anyRequest().authenticated() บังคับอยู่แล้ว ไม่ถึง controller ถ้าไม่ล็อกอิน)
 */
@RestController
@RequestMapping("/api/favorites")
public class FavoriteController {

    private final FavoriteService favoriteService;

    public FavoriteController(FavoriteService favoriteService) {
        this.favoriteService = favoriteService;
    }

    @GetMapping
    public List<ProductResponse> getFavorites() {
        return favoriteService.getFavorites();
    }

    @PostMapping
    public List<ProductResponse> addFavorite(@Valid @RequestBody FavoriteRequest request) {
        return favoriteService.addFavorite(request.getProductId());
    }

    @DeleteMapping("/{productId}")
    public List<ProductResponse> removeFavorite(@PathVariable Integer productId) {
        return favoriteService.removeFavorite(productId);
    }
}
