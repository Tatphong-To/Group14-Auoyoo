package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.entity.Product;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** การหาแบรนด์จากชื่อสินค้าทดสอบที่ scraper/tests/test_brand_resolver.py — ที่นี่ทดสอบว่า backend ใช้ display_brand */
class BrandResolverTest {

    @Test
    void isKnown() {
        assertThat(BrandResolver.isKnown("GALAX")).isTrue();
        assertThat(BrandResolver.isKnown("Unknown")).isFalse();
        assertThat(BrandResolver.isKnown(" ")).isFalse();
        assertThat(BrandResolver.isKnown(null)).isFalse();
    }

    @Test
    void productResponse_usesDisplayBrand_andKeepsStoreBrandUntouched() {
        Product p = new Product();
        p.setId(1);
        p.setBrand("Unknown");
        p.setDisplayBrand("GALAX");
        p.setProductName("VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 - 8GB GDDR7");
        assertThat(ProductResponse.from(p).getBrand()).isEqualTo("GALAX");
        assertThat(p.getBrand()).isEqualTo("Unknown");
    }

    @Test
    void productResponse_beforeBackfill_fallsBackToStoreBrand() {
        Product p = new Product();
        p.setId(1);
        p.setBrand("HP");
        assertThat(ProductResponse.from(p).getBrand()).isEqualTo("HP");
    }
}
