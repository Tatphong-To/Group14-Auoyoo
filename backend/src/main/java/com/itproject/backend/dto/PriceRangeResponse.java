package com.itproject.backend.dto;

import java.math.BigDecimal;

/** ช่วงราคาจริงของหมวด (null = หมวดนี้ไม่มีสินค้าที่มีราคา) */
public record PriceRangeResponse(BigDecimal min, BigDecimal max) {
}
