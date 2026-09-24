package com.itproject.backend.llm;

import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecommendationQueryParserTest {

    private CategoryGroupRepository categoryGroupRepository;
    private ProductRepository productRepository;
    private RecommendationQueryParser parser;

    @BeforeEach
    void setUp() {
        categoryGroupRepository = mock(CategoryGroupRepository.class);
        productRepository = mock(ProductRepository.class);

        List<CategoryGroup> groups = List.of(
                new CategoryGroup(1L, "อุปกรณ์ทั้งหมด", null, null, null, 1),
                new CategoryGroup(10L, "โน้ตบุ๊ค", null, 1L, "Notebook", 8),
                new CategoryGroup(6L, "เมาส์", null, 1L, "Mouse", 6)
        );
        when(categoryGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(groups);
        when(productRepository.findAllDistinctBrands()).thenReturn(List.of("ASUS", "HP", "Lenovo"));

        parser = new RecommendationQueryParser(categoryGroupRepository, productRepository);
    }

    // ---- ของเดิม (regression) ----

    @Test
    void parsesCategoryAndMaxBudget_existingPattern() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊คทำงานออฟฟิศ งบ 20000");

        assertThat(result.isUnderstood()).isTrue();
        assertThat(result.category()).isEqualTo("Notebook");
        assertThat(result.maxPrice()).isEqualByComparingTo("20000");
        assertThat(result.minPrice()).isNull();
    }

    @Test
    void parsesToneMarkVariant_regression() {
        RecommendationQueryParser.ParsedQuery result =
                parser.parse("ช่วยแนะนำโน๊ตบุ๊ค HP หน่อย ไม่เกิน 30000");

        assertThat(result.isUnderstood()).isTrue();
        assertThat(result.category()).isEqualTo("Notebook");
        assertThat(result.brand()).isEqualTo("HP");
        assertThat(result.maxPrice()).isEqualByComparingTo("30000");
    }

    @Test
    void parsesExistingBudgetPhrasings_regression() {
        assertThat(parser.parse("โน้ตบุ๊ค ราคาไม่เกิน 30000").maxPrice()).isEqualByComparingTo("30000");
        assertThat(parser.parse("โน้ตบุ๊ค งบไม่เกิน 25000").maxPrice()).isEqualByComparingTo("25000");
        assertThat(parser.parse("โน้ตบุ๊ค 30000 บาท").maxPrice()).isEqualByComparingTo("30000");
    }

    // ---- ของใหม่ ----

    @Test
    void extractsBrandWithoutCategoryMatch() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("อยากได้ยี่ห้อ HP สักตัว");

        assertThat(result.category()).isNull();
        assertThat(result.isUnderstood()).isFalse();
        assertThat(result.brand()).isEqualTo("HP");
    }

    @Test
    void parsesPriceRange() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊ค งบ 10000-20000");

        assertThat(result.category()).isEqualTo("Notebook");
        assertThat(result.minPrice()).isEqualByComparingTo("10000");
        assertThat(result.maxPrice()).isEqualByComparingTo("20000");
    }

    @Test
    void parsesPriceRangeWithThaiConnector() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊ค ระหว่าง 10000 ถึง 20000");

        assertThat(result.minPrice()).isEqualByComparingTo("10000");
        assertThat(result.maxPrice()).isEqualByComparingTo("20000");
    }

    @Test
    void parsesMinPriceOnly() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊ค ตั้งแต่ 15000");

        assertThat(result.category()).isEqualTo("Notebook");
        assertThat(result.minPrice()).isEqualByComparingTo("15000");
        assertThat(result.maxPrice()).isNull();
    }

    @Test
    void matchesCategoryBySynonym() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("อยากได้แล็ปท็อปสักเครื่อง");

        assertThat(result.isUnderstood()).isTrue();
        assertThat(result.category()).isEqualTo("Notebook");
    }
}
