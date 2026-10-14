package com.itproject.backend.controller;

import com.itproject.backend.repository.ProductRepository;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * หน้า /category ผ่าน HTTP + ข้อมูลสินค้าจริงใน DB (อ่านอย่างเดียว ไม่แก้ข้อมูล)
 * เมนูมาจาก category_menu (migration 011) — category_group ของ AI ไม่เกี่ยว
 */
@SpringBootTest
class CategoryCatalogTest {

    @Autowired private WebApplicationContext context;
    @Autowired private ProductRepository productRepository;

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        assumeThat(productRepository.count()).as("ต้องมีสินค้าใน DB").isPositive();
    }

    private String getJson(String url) throws Exception {
        return mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    // ===================== เมนูหมวดหมู่ =====================

    @Test
    void tree_listsEachDbCategory_withItsOwnSlugAndIcon_andHidesCategoriesWithoutProducts() throws Exception {
        String body = getJson("/api/categories");
        List<String> roots = JsonPath.read(body, "$[*].name");
        assertThat(roots).startsWith("อุปกรณ์ทั้งหมด", "คอมพิวเตอร์เซ็ต");
        assertThat(roots).doesNotContain("แท็บเล็ต"); // ยังไม่มีสินค้าหมวด Tablet -> ซ่อน

        List<String> children = JsonPath.read(body, "$[0].children[*].name");
        assertThat(children).containsExactly("อุปกรณ์เสริม", "ฮาร์ดแวร์คอมพิวเตอร์", "หูฟัง", "คีย์บอร์ด", "จอมอนิเตอร์",
                "เมาส์", "แผ่นรองเมาส์", "โน้ตบุ๊ก", "ปริ้นเตอร์", "ลำโพง");
        List<String> slugs = JsonPath.read(body, "$[0].children[*].slug");
        assertThat(slugs).containsExactly("accessories", "computer-hardware", "headphone", "keyboard", "monitor",
                "mouse", "mouse-pad", "notebook", "printer", "speaker");
        List<String> keys = JsonPath.read(body, "$[0].children[*].categoryKey");
        assertThat(keys).allMatch(k -> !k.contains(",")); // หมวดเดี่ยวทั้งหมด
        List<String> icons = JsonPath.read(body, "$[0].children[*].icon");
        assertThat(icons).doesNotContainNull().doesNotHaveDuplicates();

        // จำนวนของแต่ละหมวด = จำนวนสินค้าในหมวดนั้นใน DB
        long headphones = ((Number) JsonPath.read(body, "$[0].children[2].count")).longValue();
        assertThat(headphones).isEqualTo(productCounts().getOrDefault("Headphone", 0L));
        assertThat((String) JsonPath.read(body, "$[1].children[0].slug")).isEqualTo("computer-set");
    }

    @Test
    void brands_areSortedByProductCount_withUnknownLast() throws Exception {
        String body = getJson("/api/categories/brands?categoryKey=Notebook");
        List<String> brands = JsonPath.read(body, "$[*].brand");
        List<Number> counts = JsonPath.read(body, "$[*].count");
        assumeThat(brands).contains("Unknown");
        assertThat(brands.get(brands.size() - 1)).isEqualTo("Unknown");
        List<Long> known = counts.subList(0, counts.size() - 1).stream().map(Number::longValue).toList();
        assertThat(known).isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }

    // ===================== ตัวกรองสินค้า =====================

    @Test
    void severalCategoriesInOneRequest_returnProductsFromEachOfThem() throws Exception {
        String body = getJson("/api/products?category=Headphone,Speaker&size=200");
        List<String> categories = JsonPath.read(body, "$.content[*].category");
        assertThat(categories).isNotEmpty().allMatch(c -> c.equals("Headphone") || c.equals("Speaker"));
        long total = ((Number) JsonPath.read(body, "$.totalElements")).longValue();
        Map<String, Long> counts = productCounts();
        assertThat(total).isEqualTo(counts.getOrDefault("Headphone", 0L) + counts.getOrDefault("Speaker", 0L));
    }

    @Test
    void multipleBrands_matchIgnoringCase() throws Exception {
        String body = getJson("/api/products?category=Notebook&brand=hp&brand=asus&size=500");
        List<String> brands = JsonPath.read(body, "$.content[*].brand");
        assumeThat(brands).isNotEmpty();
        assertThat(brands).allMatch(b -> b.equals("HP") || b.equals("ASUS"));
        assertThat(brands).contains("HP", "ASUS");
    }

    @Test
    void priceRange_filtersAndBoundsAreTheRealMinAndMaxOfTheCategory() throws Exception {
        String bounds = getJson("/api/products/price-range?category=Notebook");
        double min = ((Number) JsonPath.read(bounds, "$.min")).doubleValue();
        double max = ((Number) JsonPath.read(bounds, "$.max")).doubleValue();
        assertThat(min).isPositive().isLessThan(max);

        String body = getJson("/api/products?category=Notebook&minPrice=20000&maxPrice=30000&size=500");
        List<Number> mins = JsonPath.read(body, "$.content[*].priceMin");
        List<Number> maxes = JsonPath.read(body, "$.content[*].priceMax");
        assertThat(mins).allMatch(p -> p.doubleValue() >= 20000);
        assertThat(maxes).allMatch(p -> p.doubleValue() <= 30000);

        String all = getJson("/api/products/price-range");
        assertThat(((Number) JsonPath.read(all, "$.min")).doubleValue()).isLessThanOrEqualTo(min);
        assertThat(((Number) JsonPath.read(all, "$.max")).doubleValue()).isGreaterThanOrEqualTo(max);
        String none = getJson("/api/products/price-range?category=Tablet");
        assertThat((Object) JsonPath.read(none, "$.min")).isNull();
    }

    @Test
    void paging_nineItemsPerPage_andPagesDoNotOverlap() throws Exception {
        String first = getJson("/api/products?category=Notebook&page=0&size=9&sort=id");
        String second = getJson("/api/products?category=Notebook&page=1&size=9&sort=id");
        List<Integer> a = JsonPath.read(first, "$.content[*].id");
        List<Integer> b = JsonPath.read(second, "$.content[*].id");
        assertThat(a).hasSize(9);
        assertThat(b).isNotEmpty().doesNotContainAnyElementsOf(a);
        int totalPages = JsonPath.read(first, "$.totalPages");
        long total = ((Number) JsonPath.read(first, "$.totalElements")).longValue();
        assertThat(totalPages).isEqualTo((int) Math.ceil(total / 9.0));
    }

    @Test
    void noMatches_returnsAnEmptyPage() throws Exception {
        String body = getJson("/api/products?category=Notebook&brand=no-such-brand-xyz");
        assertThat((List<?>) JsonPath.read(body, "$.content")).isEmpty();
        assertThat((Integer) JsonPath.read(body, "$.totalPages")).isZero();
    }

    private Map<String, Long> productCounts() {
        return productRepository.countByCategory().stream()
                .collect(java.util.stream.Collectors.toMap(ProductRepository.CategoryCount::getCategory, ProductRepository.CategoryCount::getCount));
    }
}
