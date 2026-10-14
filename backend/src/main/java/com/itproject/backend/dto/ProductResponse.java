package com.itproject.backend.dto;

import com.itproject.backend.entity.Product;
import com.itproject.backend.service.BrandResolver;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProductResponse {
    private Integer  id;
    private String category;
    private String brand;
    private String productName;
    private String specification;
    private BigDecimal priceMin;
    private BigDecimal priceMax;
    private String url;
    private String image;
    private String source;
    /** วันที่ดึงราคามาจากร้าน (products.scrape_datetime) — frontend แสดง "ราคา ณ วันที่ ..." ; JSON เป็น "yyyy-MM-dd" */
    private LocalDate priceAsOf;

    /** ไม่มีวันที่ราคา (เช่นข้อมูลทดสอบ) */
    public ProductResponse(Integer id, String category, String brand, String productName, String specification,
                           BigDecimal priceMin, BigDecimal priceMax, String url, String image, String source) {
        this(id, category, brand, productName, specification, priceMin, priceMax, url, image, source, null);
    }

    /**
     * แปลง entity เป็น response — ใช้ที่เดียวทั้ง ProductService / FavoriteService / RecommendationService
     * แบรนด์ "Unknown" (ร้านไม่ระบุ) -> หาจากชื่อสินค้า (BrandResolver) ทุกหน้าที่แสดงแบรนด์จึงได้ค่าเดียวกัน
     */
    public static ProductResponse from(Product p) {
        return new ProductResponse(
                p.getId(), p.getCategory(), BrandResolver.resolve(p.getBrand(), p.getProductName()), p.getProductName(),
                p.getSpecification(), p.getPriceMin(), p.getPriceMax(),
                p.getUrl(), p.getImage(), p.getSource(),
                p.getScrapeDatetime() == null ? null : p.getScrapeDatetime().toLocalDate()
        );
    }
}
