package com.itproject.backend.llm;

import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RecommendationQueryParserTest {

    /** ตรงกับ category_group จริงใน DB (database/migrations/001_create_category_group.sql, ตรวจผ่าน /api/categories แล้ว) */
    private static final List<CategoryGroup> DB_GROUPS = List.of(
            new CategoryGroup(1L, "อุปกรณ์ทั้งหมด", null, null, null, 1),
            new CategoryGroup(2L, "คอมพิวเตอร์เซ็ต", null, null, null, 2),
            new CategoryGroup(3L, "อุปกรณ์เสริม", null, 1L, "Accessories", 1),
            new CategoryGroup(4L, "ฮาร์ดแวร์คอมพิวเตอร์", null, 1L, "Computer Hardware", 2),
            new CategoryGroup(5L, "หูฟัง", null, 1L, "Headphone", 3),
            new CategoryGroup(6L, "คีย์บอร์ด", null, 1L, "Keyboard", 4),
            new CategoryGroup(7L, "จอมอนิเตอร์", null, 1L, "Monitor", 5),
            new CategoryGroup(8L, "เมาส์", null, 1L, "Mouse", 6),
            new CategoryGroup(9L, "แผ่นรองเมาส์", null, 1L, "Mouse Pad", 7),
            new CategoryGroup(10L, "โน้ตบุ๊ค", null, 1L, "Notebook", 8),
            new CategoryGroup(11L, "ปริ้นเตอร์", null, 1L, "Printer", 9),
            new CategoryGroup(12L, "ลำโพง", null, 1L, "Speaker", 10),
            new CategoryGroup(13L, "คอมพิวเตอร์เซ็ต", null, 2L, "Computer Set,Computer / PC", 1)
    );

    private CategoryGroupRepository categoryGroupRepository;
    private ProductRepository productRepository;
    private RecommendationQueryParser parser;

    @BeforeEach
    void setUp() {
        categoryGroupRepository = mock(CategoryGroupRepository.class);
        productRepository = mock(ProductRepository.class);

        when(categoryGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(DB_GROUPS);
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

    // ---- รูปสะกด/คำพ้อง (A1) + longest match (A2) ----

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = '|', textBlock = """
            อยากได้โน้ตบุ๊กเรียนหนังสือ งบไม่เกิน 25000 | Notebook
            โน้ตบุ๊ค งบไม่เกิน 25000                    | Notebook
            โน๊ตบุ๊ค งบ 20000                           | Notebook
            โน๊ตบุ๊ก ราคาไม่เกิน 30000                  | Notebook
            โน้ตบุค 15000 บาท                           | Notebook
            NoteBook งบ 30000                           | Notebook
            laptop ทำงาน                                | Notebook
            แล็ปท็อป Asus ราคา 30000-40000              | Notebook
            แลปท็อปเล่นเกม                              | Notebook
            แลปทอป                                      | Notebook
            คอมพกพา                                     | Notebook
            เมาส์ไร้สาย                                 | Mouse
            เม้าส์ gaming                               | Mouse
            wireless mouse                              | Mouse
            แผ่นรองเมาส์ งบไม่เกิน 300                  | Mouse Pad
            แผ่นรองเม้าส์ใหญ่ๆ                          | Mouse Pad
            mouse pad                                   | Mouse Pad
            MousePad ขนาดใหญ่                           | Mouse Pad
            คีย์บอร์ด mechanical                        | Keyboard
            คีบอร์ดไร้สาย                               | Keyboard
            keyboard                                    | Keyboard
            จอมอนิเตอร์ 27 นิ้ว                         | Monitor
            จอคอม 24 นิ้ว งบ 5000                       | Monitor
            monitor 144hz                               | Monitor
            หูฟังบลูทูธ                                 | Headphone
            headset เล่นเกม                             | Headphone
            ปริ้นเตอร์ใช้ที่บ้าน                        | Printer
            เครื่องปริ้น                                | Printer
            เครื่องพิมพ์                                | Printer
            ลำโพงบลูทูธ                                 | Speaker
            speaker                                     | Speaker
            คอมพิวเตอร์เซ็ต                             | Computer Set,Computer / PC
            คอมตั้งโต๊ะ                                 | Computer Set,Computer / PC
            ฮาร์ดแวร์คอมพิวเตอร์                        | Computer Hardware
            อุปกรณ์เสริม                                | Accessories
            คีย์บอร์ดกับเมาส์                           | Keyboard
            เมาส์กับคีย์บอร์ด                           | Mouse
            """)
    void recognisesCommonSpellingsAndSynonyms(String message, String expectedCategory) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message.strip());

        assertThat(result.category()).isEqualTo(expectedCategory);
        assertThat(result.unsupportedCategory()).isFalse();
    }

    @ParameterizedTest(name = "\"{0}\" -> not understood")
    @CsvSource(delimiter = '|', textBlock = """
            แนะนำของใช้ไอทีหน่อย
            วันนี้อากาศเป็นยังไง
            อยากเขียน program
            """)
    void unrelatedTextIsNotUnderstood(String message) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message.strip());

        assertThat(result.category()).isNull();
        assertThat(result.unsupportedCategory()).isFalse();
    }

    @Test
    void mousePadIsNeverTreatedAsMouse_evenWhenShopHasNoMousePadCategory() {
        List<CategoryGroup> withoutMousePad = DB_GROUPS.stream()
                .filter(g -> !"Mouse Pad".equals(g.getCategoryKey()))
                .toList();
        when(categoryGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(withoutMousePad);

        RecommendationQueryParser.ParsedQuery result = parser.parse("แผ่นรองเมาส์ งบไม่เกิน 300");

        assertThat(result.category()).isNull();
        assertThat(result.unsupportedCategory()).isTrue();
    }

    // ---- แบรนด์ (B5) ----

    @Test
    void brandNotSoldInShop_isReportedAsUnknownAndNotUsedAsFilter() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊ค Apple งบไม่เกิน 40000");

        assertThat(result.category()).isEqualTo("Notebook");
        assertThat(result.brand()).isNull();
        assertThat(result.unknownBrand()).isEqualTo("Apple");
    }

    @Test
    void aliasMapsToBrandName() {
        assertThat(parser.parse("อยากได้ macbook สักเครื่อง โน้ตบุ๊ค").unknownBrand()).isEqualTo("Apple");
        assertThat(parser.parse("โน้ตบุ๊ค แอปเปิ้ล").unknownBrand()).isEqualTo("Apple");
    }

    @Test
    void brandInCatalog_isAFilterNotUnknown() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("แล็ปท็อป asus ราคา 30000-40000");

        assertThat(result.brand()).isEqualTo("ASUS");
        assertThat(result.unknownBrand()).isNull();
    }

    @Test
    void productLineIsNotReportedAsUnknownBrand() {
        assertThat(parser.parse("โน้ตบุ๊ค ROG เล่นเกม").unknownBrand()).isNull();
    }

    @Test
    void shortBrandOnlyMatchesWholeWord() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊คเขียน php");

        assertThat(result.brand()).isNull();
        assertThat(result.unknownBrand()).isNull();
    }

    @Test
    void productTypeWeDoNotSell_isUnsupported() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("มือถือ งบ 10000");

        assertThat(result.category()).isNull();
        assertThat(result.unsupportedCategory()).isTrue();
    }
}
