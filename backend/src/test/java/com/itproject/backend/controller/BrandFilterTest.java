package com.itproject.backend.controller;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * แบรนด์ในเมนูด้านข้าง + ตัวกรอง ?brand= ใช้ display_brand (migration 014) กับข้อมูลจริงใน DB (อ่านอย่างเดียว)
 * ต้องรัน migration 014 + scraper/processing/backfill_brands.py แล้ว
 */
@SpringBootTest
class BrandFilterTest {

    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    private String body(org.springframework.test.web.servlet.RequestBuilder request) throws Exception {
        return mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void brandGalax_findsJibProductsWhoseStoreBrandIsUnknown() throws Exception {
        Integer jibGalax = jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE display_brand = 'GALAX' AND source = 'JIB' AND brand = 'Unknown'", Integer.class);
        Integer allGalax = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE display_brand = 'GALAX'", Integer.class);
        assertThat(jibGalax).as("ต้อง backfill display_brand แล้ว").isPositive();

        String json = body(get("/api/products").param("brand", "galax").param("size", "200"));
        List<String> sources = JsonPath.read(json, "$.content[*].source");
        List<String> brands = JsonPath.read(json, "$.content[*].brand");
        Integer total = JsonPath.read(json, "$.totalElements");

        assertThat(total).isEqualTo(allGalax);
        assertThat(sources).contains("JIB");
        assertThat(brands).containsOnly("GALAX");
    }

    @Test
    void sidebarBrands_countDisplayBrand_andMatchTheFilter() throws Exception {
        String json = body(get("/api/categories/brands").param("categoryKey", "Computer Hardware"));
        List<Map<String, Object>> list = JsonPath.read(json, "$");
        Map<String, Object> galax = list.stream().filter(b -> "GALAX".equals(b.get("brand"))).findFirst().orElseThrow();
        Integer expected = jdbc.queryForObject(
                "SELECT COUNT(*) FROM products WHERE category = 'Computer Hardware' AND display_brand = 'GALAX'", Integer.class);
        assertThat(((Number) galax.get("count")).intValue()).isEqualTo(expected);

        // จำนวนในเมนู = จำนวนที่กรองได้จริง
        String filtered = body(get("/api/products").param("category", "Computer Hardware").param("brand", "galax"));
        assertThat((Integer) JsonPath.read(filtered, "$.totalElements")).isEqualTo(expected);
    }

    @Test
    void storeBrandColumnIsUntouched() {
        Integer unknownStoreBrand = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE brand = 'Unknown'", Integer.class);
        Integer unknownDisplay = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE display_brand = 'Unknown'", Integer.class);
        assertThat(unknownStoreBrand).isGreaterThan(unknownDisplay);
    }
}
