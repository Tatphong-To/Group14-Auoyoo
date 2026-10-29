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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * GET /api/products และ /api/products/search ผ่าน security chain + GlobalExceptionHandler จริง (อ่านอย่างเดียว)
 * TC-CAT-002 ขนาดหน้า 1/100/101 — ข้อกำหนดคือ spring.data.web.pageable.max-page-size=100 (application.properties)
 * TC-CAT-003 sort ด้วยฟิลด์ที่ไม่มีจริง -> 400 (handler PropertyReferenceException)
 * TC-CAT-004 เรียงตามราคาผ่าน HTTP แล้วสินค้าไม่มีราคาอยู่ท้ายทั้งสองทิศ (ProductService.withNullsLast)
 * TC-CAT-005 search ไม่ส่ง q -> 400 (handler MissingServletRequestParameterException)
 */
@SpringBootTest
class ProductCatalogApiTest {

    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    // TC-CAT-002
    @Test
    void pageSize1And100_areUsedAsIs() throws Exception {
        long total = productCount();
        if (total < 2) {
            throw new IllegalStateException("ต้องมีสินค้าอย่างน้อย 2 ชิ้นใน DB ทดสอบ");
        }

        String one = getJson("/api/products?size=1&sort=id");
        assertThat((Integer) JsonPath.read(one, "$.size")).isEqualTo(1);
        assertThat((List<?>) JsonPath.read(one, "$.content")).hasSize(1);

        String hundred = getJson("/api/products?size=100&sort=id");
        assertThat((Integer) JsonPath.read(hundred, "$.size")).isEqualTo(100);
        assertThat((List<?>) JsonPath.read(hundred, "$.content")).hasSize((int) Math.min(total, 100));
    }

    // TC-CAT-002: เกินเพดาน -> ไม่ error แต่ถูกจำกัดที่ 100 ตาม max-page-size
    @Test
    void pageSize101_isCappedAt100() throws Exception {
        String body = getJson("/api/products?size=101&sort=id");
        assertThat((Integer) JsonPath.read(body, "$.size")).isEqualTo(100);
        assertThat((List<?>) JsonPath.read(body, "$.content")).hasSizeLessThanOrEqualTo(100);
    }

    // TC-CAT-003
    @Test
    void sortByUnknownField_returns400Not500() throws Exception {
        mvc.perform(get("/api/products").param("sort", "unknownField,asc"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/products").param("sort", "unknownField"))
                .andExpect(status().isBadRequest());
    }

    // TC-CAT-004
    @Test
    void sortByPriceOverHttp_putsProductsWithoutPriceLast_inBothDirections() throws Exception {
        long unpriced = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE price_min IS NULL", Long.class);
        long priced = jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE price_min IS NOT NULL", Long.class);
        if (unpriced < 1 || priced < 2) {
            throw new IllegalStateException("ต้องมีสินค้าไม่มีราคาอย่างน้อย 1 ชิ้น และมีราคาอย่างน้อย 2 ชิ้นใน DB ทดสอบ");
        }

        for (String direction : new String[] {"asc", "desc"}) {
            List<Double> prices = allPricesSortedBy("priceMin," + direction);
            assertThat(prices).hasSize((int) (unpriced + priced));

            int firstNull = prices.indexOf(null);
            assertThat(firstNull).as("มีสินค้าไม่มีราคาในผลลัพธ์ (%s)", direction).isEqualTo((int) priced);
            assertThat(prices.subList(firstNull, prices.size())).as("ไม่มีราคาอยู่ท้ายสุด (%s)", direction).containsOnlyNulls();

            List<Double> pricedPart = prices.subList(0, firstNull);
            assertThat(pricedPart).doesNotContainNull();
            if ("asc".equals(direction)) {
                assertThat(pricedPart).isSorted();
            } else {
                assertThat(pricedPart).isSortedAccordingTo(Comparator.reverseOrder());
            }
        }
    }

    // TC-CAT-005
    @Test
    void searchWithoutQ_returns400() throws Exception {
        mvc.perform(get("/api/products/search"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing required parameter: q"));
    }

    /** ไล่ทุกหน้า (หน้าละ 100, เรียง id ต่อท้ายให้ลำดับคงที่ข้ามหน้า) แล้วคืน priceMin ตามลำดับ — null = สินค้าไม่มีราคา */
    private List<Double> allPricesSortedBy(String sort) throws Exception {
        List<Double> prices = new ArrayList<>();
        int totalPages = 1;
        for (int page = 0; page < totalPages; page++) {
            String body = getJson("/api/products?size=100&page=" + page + "&sort=" + sort + "&sort=id,asc");
            totalPages = JsonPath.read(body, "$.totalPages");
            List<Map<String, Object>> content = JsonPath.read(body, "$.content");
            content.forEach(p -> prices.add(p.get("priceMin") == null ? null : ((Number) p.get("priceMin")).doubleValue()));
        }
        return prices;
    }

    private long productCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM products", Long.class);
    }

    private String getJson(String url) throws Exception {
        return mvc.perform(get(url))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
