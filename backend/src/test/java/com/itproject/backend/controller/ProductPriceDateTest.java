package com.itproject.backend.controller;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.entity.Product;
import com.itproject.backend.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** วันที่ของราคามาจาก products.scrape_datetime ใน DB จริง (อ่านอย่างเดียว ไม่แก้ข้อมูลสินค้า) */
@SpringBootTest
class ProductPriceDateTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ProductRepository productRepository;

    @Test
    void productApi_returnsPriceAsOf_fromScrapeDatetime_asIsoDate() throws Exception {
        MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
        Product product = productRepository.findAll(PageRequest.of(0, 50)).stream()
                .filter(p -> p.getScrapeDatetime() != null)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("ต้องมีสินค้าที่มี scrape_datetime ใน DB"));

        mvc.perform(get("/api/products/" + product.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.priceAsOf").value(product.getScrapeDatetime().toLocalDate().toString()));
    }

    @Test
    void from_mapsDateOnly_andToleratesMissingDate() {
        Product p = new Product();
        p.setId(1);
        p.setScrapeDatetime(LocalDateTime.of(2026, 8, 20, 23, 59, 59));
        assertThat(ProductResponse.from(p).getPriceAsOf()).hasToString("2026-08-20");

        p.setScrapeDatetime(null);
        assertThat(ProductResponse.from(p).getPriceAsOf()).isNull();
    }
}
