package com.itproject.backend.dto;

import com.itproject.backend.entity.Product;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.List;

/**
 * สินค้าในรายการโปรด = ProductResponse + เวลาที่บันทึก + ป้ายสเปกเด่น (หน้า /favorites)
 * ฟิลด์ของสินค้าเหมือน ProductResponse ทุกอย่าง ที่อื่นที่อ่านรายการโปรด (ปุ่มหัวใจ, ตัวเลขใน navbar) จึงใช้ต่อได้
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
public class FavoriteProductResponse extends ProductResponse {

    /** เวลาที่กดบันทึก (favorites.created_at) — null = ข้อมูลเก่าไม่มีเวลา */
    private Instant savedAt;
    /** สเปกเด่นไม่เกิน 3 อัน (SpecHighlights) */
    private List<String> highlights;

    public static FavoriteProductResponse from(Product p, Instant savedAt, List<String> highlights) {
        FavoriteProductResponse r = new FavoriteProductResponse();
        ProductResponse base = ProductResponse.from(p);
        r.setId(base.getId());
        r.setCategory(base.getCategory());
        r.setBrand(base.getBrand());
        r.setProductName(base.getProductName());
        r.setSpecification(base.getSpecification());
        r.setPriceMin(base.getPriceMin());
        r.setPriceMax(base.getPriceMax());
        r.setUrl(base.getUrl());
        r.setImage(base.getImage());
        r.setSource(base.getSource());
        r.setPriceAsOf(base.getPriceAsOf());
        r.setSavedAt(savedAt);
        r.setHighlights(highlights);
        return r;
    }
}
