package com.itproject.backend.llm;

import com.itproject.backend.entity.CategoryGroup;
import com.itproject.backend.repository.CategoryGroupRepository;
import com.itproject.backend.llm.RecommendationQueryParser.Persona;
import com.itproject.backend.llm.RecommendationQueryParser.PriceTier;
import com.itproject.backend.repository.ProductRepository;
import com.itproject.backend.service.CategoryPriceRangeCache;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
    private CategoryPriceRangeCache priceRangeCache;
    private RecommendationQueryParser parser;

    @BeforeEach
    void setUp() {
        categoryGroupRepository = mock(CategoryGroupRepository.class);
        productRepository = mock(ProductRepository.class);
        priceRangeCache = mock(CategoryPriceRangeCache.class);

        when(categoryGroupRepository.findAllByOrderBySortOrderAsc()).thenReturn(DB_GROUPS);
        when(productRepository.findAllDistinctBrands()).thenReturn(List.of("ASUS", "HP", "Lenovo"));
        // P30/P70 จริงจาก DB (ตรวจ 2026-09-27)
        when(priceRangeCache.boundsFor(any())).thenReturn(Optional.empty());
        when(priceRangeCache.boundsFor("Headphone")).thenReturn(Optional.of(
                new CategoryPriceRangeCache.PriceBounds(new BigDecimal("890"), new BigDecimal("2990"))));
        when(priceRangeCache.boundsFor("Notebook")).thenReturn(Optional.of(
                new CategoryPriceRangeCache.PriceBounds(new BigDecimal("27490"), new BigDecimal("45990"))));

        parser = new RecommendationQueryParser(categoryGroupRepository, productRepository, priceRangeCache);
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
        assertThat(result.brand()).isEqualTo("HP");
        // มีแบรนด์ก็ค้นทุกหมวดได้ ไม่ต้องบังคับให้ระบุหมวด
        assertThat(result.isUnderstood()).isTrue();
    }

    @Test
    void brandAndBudgetWithoutCategory_isUnderstood() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("อยากได้ asus งบ 20000");

        assertThat(result.category()).isNull();
        assertThat(result.brand()).isEqualTo("ASUS");
        assertThat(result.maxPrice()).isEqualByComparingTo("20000");
        assertThat(result.isUnderstood()).isTrue();
    }

    @Test
    void budgetOnlyOrTierOnly_isUnderstood() {
        assertThat(parser.parse("ขอของงบ 500").isUnderstood()).isTrue();
        RecommendationQueryParser.ParsedQuery tierOnly = parser.parse("อยากได้ของราคานักศึกษา");
        assertThat(tierOnly.priceTier()).isEqualTo(PriceTier.BUDGET);
        assertThat(tierOnly.maxPrice()).isNull(); // ไม่รู้หมวดเลยไม่มี percentile ให้ใช้
        assertThat(tierOnly.isUnderstood()).isTrue();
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
    void parsesPriceRangeWithBahtSuffixOrPriceWord() {
        RecommendationQueryParser.ParsedQuery suffix = parser.parse("โน้ตบุ๊ค 10000-20000 บาท");
        assertThat(suffix.minPrice()).isEqualByComparingTo("10000");
        assertThat(suffix.maxPrice()).isEqualByComparingTo("20000");

        RecommendationQueryParser.ParsedQuery priceWord = parser.parse("แล็ปท็อป ราคา 30000-40000");
        assertThat(priceWord.minPrice()).isEqualByComparingTo("30000");
        assertThat(priceWord.maxPrice()).isEqualByComparingTo("40000");
    }

    // เคยถูกอ่านเป็นงบ 24-27 บาท แล้วค้นทุกหมวด ได้แผ่นรองเมาส์แทนจอ
    @Test
    void screenSizeRange_isNotAPriceRange() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("จอ 24-27 นิ้ว");

        assertThat(result.category()).isEqualTo("Monitor");
        assertThat(result.minPrice()).isNull();
        assertThat(result.maxPrice()).isNull();
    }

    @ParameterizedTest(name = "\"{0}\" -> {1}, no price")
    @CsvSource(delimiter = '|', textBlock = """
            คอม i5-12400 ฮาร์ดแวร์           | Computer Hardware
            การ์ดจอ rtx 3060-4060            | Computer Hardware
            การ์ดจอ rtx 3060 ถึง 4060        | Computer Hardware
            """)
    void modelNumberRange_isNotAPriceRange(String message, String expectedCategory) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message.strip());

        assertThat(result.category()).isEqualTo(expectedCategory);
        assertThat(result.minPrice()).isNull();
        assertThat(result.maxPrice()).isNull();
    }

    // ---- ภาษาอังกฤษ ----

    // เดิมจับหมวดได้แต่เมินราคาเงียบ ๆ — ได้สินค้าทุกราคา
    @ParameterizedTest(name = "\"{0}\" -> {1}, max {2}")
    @CsvSource(delimiter = '|', textBlock = """
            headphone budget 1000            | Headphone | 1000
            notebook under 20000 baht        | Notebook  | 20000
            mouse 500 baht                   | Mouse     | 500
            mouse 500 thb                    | Mouse     | 500
            mouse 500 bath                   | Mouse     | 500
            keyboard below 1500              | Keyboard  | 1500
            monitor less than 8000           | Monitor   | 8000
            หูฟัง under 1000                  | Headphone | 1000
            headphones under 1000            | Headphone | 1000
            laptop under 20k                 | Notebook  | 20000
            โน้ตบุ๊ค งบ 2 หมื่น                 | Notebook  | 20000
            หูฟัง งบ 1.5 พัน                   | Headphone | 1500
            """)
    void parsesEnglishAndUnitBudget(String message, String category, String max) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message.strip());

        assertThat(result.category()).isEqualTo(category);
        assertThat(result.maxPrice()).isEqualByComparingTo(max);
        assertThat(result.minPrice()).isNull();
    }

    @Test
    void parsesEnglishPriceRangeAndMinimum() {
        RecommendationQueryParser.ParsedQuery between = parser.parse("notebook between 15000 and 25000");
        assertThat(between.minPrice()).isEqualByComparingTo("15000");
        assertThat(between.maxPrice()).isEqualByComparingTo("25000");

        RecommendationQueryParser.ParsedQuery suffix = parser.parse("mouse 300 to 800 baht");
        assertThat(suffix.minPrice()).isEqualByComparingTo("300");
        assertThat(suffix.maxPrice()).isEqualByComparingTo("800");

        RecommendationQueryParser.ParsedQuery thaiUnits = parser.parse("โน้ตบุ๊ค งบ 1-2 หมื่น");
        assertThat(thaiUnits.minPrice()).isEqualByComparingTo("10000");
        assertThat(thaiUnits.maxPrice()).isEqualByComparingTo("20000");

        assertThat(parser.parse("notebook at least 30000").minPrice()).isEqualByComparingTo("30000");
    }

    @Test
    void englishWordsInsideOtherWordsOrUnitsAreNotPrices() {
        RecommendationQueryParser.ParsedQuery overEar = parser.parse("over-ear headphones");
        assertThat(overEar.category()).isEqualTo("Headphone");
        assertThat(overEar.minPrice()).isNull();

        RecommendationQueryParser.ParsedQuery fourK = parser.parse("4k monitor");
        assertThat(fourK.category()).isEqualTo("Monitor");
        assertThat(fourK.minPrice()).isNull();
        assertThat(fourK.maxPrice()).isNull();
    }

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = '|', textBlock = """
            headphones                   | Headphone
            earbuds                      | Headphone
            wireless mice                | Mouse
            gaming mouses                | Mouse
            mouse pads                   | Mouse Pad
            mechanical keyboards         | Keyboard
            gaming laptops               | Notebook
            monitors                     | Monitor
            speakers                     | Speaker
            printers                     | Printer
            """)
    void recognisesEnglishPlurals(String message, String expectedCategory) {
        assertThat(parser.parse(message.strip()).category()).isEqualTo(expectedCategory);
    }

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = '|', textBlock = """
            3 pieces of headphones         | 3
            mouse 5 items                  | 5
            keyboard 2 units               | 2
            1 piece mouse                  | 1
            headphones 3 to 5 items        | 5
            """)
    void parsesEnglishQuantity(String message, int expected) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message.strip());

        assertThat(result.requestedQuantity()).isEqualTo(expected);
        assertThat(result.minPrice()).isNull();
        assertThat(result.maxPrice()).isNull();
    }

    @Test
    void englishTierWords_andExplicitNumberStillWins() {
        RecommendationQueryParser.ParsedQuery cheap = parser.parse("cheap headphones");
        assertThat(cheap.priceTier()).isEqualTo(PriceTier.BUDGET);
        assertThat(cheap.maxPrice()).isEqualByComparingTo("890");

        assertThat(parser.parse("premium laptop").priceTier()).isEqualTo(PriceTier.PREMIUM);

        RecommendationQueryParser.ParsedQuery budgetWithNumber = parser.parse("student headphones budget 1000");
        assertThat(budgetWithNumber.priceTier()).isEqualTo(PriceTier.NONE);
        assertThat(budgetWithNumber.maxPrice()).isEqualByComparingTo("1000");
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
            จอ 27 นิ้ว                                  | Monitor
            การ์ดจอ rtx 4060                            | Computer Hardware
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
            พาวเวอร์แบงค์ดีๆ                            | Accessories
            แบตสำรองชาร์จเร็ว                           | Accessories
            power bank 10000mah                         | Accessories
            แรม 16gb                                    | Computer Hardware
            ซีพียูแรงๆ                                  | Computer Hardware
            คอมเล่นเกม                                  | Computer Set,Computer / PC
            soundbar                                    | Speaker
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
        assertThat(result.isUnderstood()).isFalse();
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

    // ---- จำนวนสินค้าที่ขอ ----

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = '|', textBlock = """
            ขอหูฟัง 3 ชิ้น              | 3
            ขอดูสินค้า 3 ชิ้น หูฟัง      | 3
            ขอหูฟังแค่อันเดียว           | 1
            เมาส์ชิ้นเดียวพอ             | 1
            ขอสัก 5 อัน เมาส์            | 5
            โน้ตบุ๊ค 2 เครื่อง           | 2
            คีย์บอร์ด 4 รายการ           | 4
            เมาส์ 7ตัว                  | 7
            """)
    void parsesRequestedQuantity(String message, int expected) {
        assertThat(parser.parse(message.strip()).requestedQuantity()).isEqualTo(expected);
    }

    @Test
    void quantityIsClampedTo1to10() {
        assertThat(parser.parse("ขอหูฟัง 20 ชิ้น").requestedQuantity()).isEqualTo(10);
        assertThat(parser.parse("ขอหูฟัง 999 ชิ้น").requestedQuantity()).isEqualTo(10);
        assertThat(parser.parse("ขอหูฟัง 0 ชิ้น").requestedQuantity()).isEqualTo(1);
    }

    @Test
    void noQuantityMentioned_isNull() {
        assertThat(parser.parse("โน้ตบุ๊ค งบ 20000").requestedQuantity()).isNull();
    }

    @Test
    void quantityRange_isNotReadAsPriceRange() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("ขอหูฟัง 3-5 ชิ้น");

        assertThat(result.requestedQuantity()).isEqualTo(5);
        assertThat(result.minPrice()).isNull();
        assertThat(result.maxPrice()).isNull();
    }

    @Test
    void quantityAndPriceRangeInSameMessage_bothParsed() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("หูฟัง 2 ตัว งบ 1000-2000");

        assertThat(result.requestedQuantity()).isEqualTo(2);
        assertThat(result.minPrice()).isEqualByComparingTo("1000");
        assertThat(result.maxPrice()).isEqualByComparingTo("2000");
    }

    @Test
    void modelNumberBeforeCountWord_isNotAQuantity() {
        assertThat(parser.parse("การ์ดจอ rtx 4060 ตัวไหนดี ฮาร์ดแวร์").requestedQuantity()).isNull();
        assertThat(parser.parse("โน้ตบุ๊ค i7 ตัวไหนดี").requestedQuantity()).isNull();
    }

    // ---- คำบอกราคาเชิงคุณภาพ ----

    @Test
    void studentPrice_isBudgetTier_usesCategoryP30AsMax() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("หูฟังราคานักศึกษา");

        assertThat(result.priceTier()).isEqualTo(PriceTier.BUDGET);
        assertThat(result.priceTierTerm()).isEqualTo("นักศึกษา");
        assertThat(result.maxPrice()).isEqualByComparingTo("890");
        assertThat(result.minPrice()).isNull();
    }

    @Test
    void premium_isPremiumTier_usesCategoryP70AsMin() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊คพรีเมียม");

        assertThat(result.priceTier()).isEqualTo(PriceTier.PREMIUM);
        assertThat(result.minPrice()).isEqualByComparingTo("45990");
        assertThat(result.maxPrice()).isNull();
    }

    @Test
    void tierThresholdDependsOnCategory() {
        assertThat(parser.parse("หูฟังประหยัด").maxPrice()).isEqualByComparingTo("890");
        assertThat(parser.parse("โน้ตบุ๊คประหยัด").maxPrice()).isEqualByComparingTo("27490");
    }

    @Test
    void explicitNumberBeatsTier() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("หูฟังราคานักศึกษา งบ 1000");

        assertThat(result.maxPrice()).isEqualByComparingTo("1000");
        assertThat(result.minPrice()).isNull();
        assertThat(result.priceTier()).isEqualTo(PriceTier.NONE);
        assertThat(result.priceTierTerm()).isNull();
    }

    @Test
    void programmer_isNotAPriceTier() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊คราคาโปรแกรมเมอร์");

        assertThat(result.priceTier()).isEqualTo(PriceTier.NONE);
        assertThat(result.minPrice()).isNull();
        assertThat(result.maxPrice()).isNull();
    }

    @Test
    void laptopWordContainingTop_isNotPremium() {
        assertThat(parser.parse("แล็ปท็อปสุดคุ้ม").priceTier()).isEqualTo(PriceTier.NONE);
        assertThat(parser.parse("แล็ปท็อปรุ่นท็อป").priceTier()).isEqualTo(PriceTier.PREMIUM);
    }

    @Test
    void savingPhraseNotAboutPrice_isNotBudget() {
        assertThat(parser.parse("ปริ้นเตอร์ประหยัดหมึก").priceTier()).isEqualTo(PriceTier.NONE);
    }

    @ParameterizedTest(name = "\"{0}\" -> BUDGET ({1})")
    @CsvSource(delimiter = '|', textBlock = """
            หูฟังถูกๆ                  | ถูกๆ
            ขอหูฟังถูก ๆ หน่อย         | ถูก ๆ
            หูฟังดีๆ ราคาไม่แพง        | ราคาไม่แพง
            """)
    void colloquialCheapWords_areBudgetTier(String message, String term) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message.strip());

        assertThat(result.priceTier()).isEqualTo(PriceTier.BUDGET);
        assertThat(result.priceTierTerm()).isEqualTo(term.strip());
        assertThat(result.maxPrice()).isEqualByComparingTo("890");
    }

    @Test
    void colloquialCheapWord_explicitNumberStillWins() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("หูฟัง งบ 1000 แต่ขอถูกๆ");

        assertThat(result.priceTier()).isEqualTo(PriceTier.NONE);
        assertThat(result.maxPrice()).isEqualByComparingTo("1000");
    }

    @Test
    void bothTiersMentioned_isAmbiguous() {
        assertThat(parser.parse("หูฟังหรูแต่ราคาถูก").priceTier()).isEqualTo(PriceTier.NONE);
    }

    // ---- อาชีพ (persona) — แยกจากระดับราคา ----

    @Test
    void programmerIsPersona_notPriceTier() {
        RecommendationQueryParser.ParsedQuery programmer = parser.parse("โน้ตบุ๊คสำหรับโปรแกรมเมอร์");
        RecommendationQueryParser.ParsedQuery student = parser.parse("โน้ตบุ๊คราคานักศึกษา");

        assertThat(programmer.persona()).isEqualTo(Persona.PROGRAMMER);
        assertThat(programmer.priceTier()).isEqualTo(PriceTier.NONE);
        assertThat(programmer.maxPrice()).isNull();
        assertThat(programmer.category()).isEqualTo("Notebook");

        assertThat(student.persona()).isEqualTo(Persona.NONE);
        assertThat(student.priceTier()).isEqualTo(PriceTier.BUDGET);
        assertThat(student.maxPrice()).isEqualByComparingTo("27490");
    }

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = '|', textBlock = """
            โน้ตบุ๊คสำหรับโปรแกรมเมอร์              | PROGRAMMER
            คอมเซ็ตไว้เขียนโปรแกรม                  | PROGRAMMER
            laptop for programmer                   | PROGRAMMER
            โน้ตบุ๊คราคาโปรแกรมเมอร์                | PROGRAMMER
            โน้ตบุ๊คสำหรับนักตัดต่อวิดีโอ            | VIDEO_EDITOR
            คอมเซ็ตตัดต่อวิดีโอ งบ 40000             | VIDEO_EDITOR
            notebook for video editor               | VIDEO_EDITOR
            laptop for editor                       | NONE
            โน้ตบุ๊คเล่นเกม                          | NONE
            notebook editorial                      | NONE
            """)
    void detectsPersona(String message, Persona expected) {
        assertThat(parser.parse(message.strip()).persona()).isEqualTo(expected);
    }

    // ---- persona 4 กลุ่ม ----

    @ParameterizedTest(name = "\"{0}\" -> {1}")
    @CsvSource(delimiter = '|', textBlock = """
            โน้ตบุ๊กสำหรับคนทำงาน           | OFFICE_WORKER
            โน้ตบุ๊กวัยทำงาน                 | OFFICE_WORKER
            โน้ตบุ๊กพนักงานออฟฟิศ            | OFFICE_WORKER
            โน้ตบุ๊คทำงานออฟฟิศ งบ 20000     | OFFICE_WORKER
            โน้ตบุ๊กใช้งานออฟฟิศ             | OFFICE_WORKER
            โน้ตบุ๊กทำงานเอกสาร              | OFFICE_WORKER
            หูฟังประชุมออนไลน์               | OFFICE_WORKER
            โน้ตบุ๊กสำหรับคนทำงานที่บ้าน       | OFFICE_WORKER
            notebook for office worker      | OFFICE_WORKER
            โน้ตบุ๊กเขียนโค้ด                | PROGRAMMER
            โน้ตบุ๊กเขียนโค๊ด                | PROGRAMMER
            notebook for coding             | PROGRAMMER
            laptop for developer            | PROGRAMMER
            laptop for software engineer    | PROGRAMMER
            โน้ตบุ๊กตัดต่อวีดีโอ              | VIDEO_EDITOR
            โน้ตบุ๊กตัดต่อคลิป               | VIDEO_EDITOR
            laptop for video editing        | VIDEO_EDITOR
            โน้ตบุ๊กสำหรับ influencer        | INFLUENCER
            โน้ตบุ๊กอินฟลูเอนเซอร์            | INFLUENCER
            laptop for content creator      | INFLUENCER
            โน้ตบุ๊กครีเอเตอร์                | INFLUENCER
            โน้ตบุ๊กทำคอนเทนต์               | INFLUENCER
            หูฟังสายคอนเทนต์                 | INFLUENCER
            หูฟังไลฟ์สตรีม                   | INFLUENCER
            หูฟังสตรีมเมอร์                  | INFLUENCER
            headset for streamer            | INFLUENCER
            laptop for youtuber             | INFLUENCER
            โน้ตบุ๊กยูทูบเบอร์                | INFLUENCER
            """)
    void detectsAllFourPersonas(String message, Persona expected) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message.strip());

        assertThat(result.persona()).isEqualTo(expected);
        assertThat(result.conflictingPersonas()).isEmpty();
    }

    // คำที่คล้ายแต่ไม่ได้บอก persona — ถ้าเทสต์นี้ล้ม ห้ามแก้ term list เงียบ ๆ ต้องรายงานก่อน
    @ParameterizedTest(name = "\"{0}\" -> NONE")
    @CsvSource(delimiter = '|', textBlock = """
            คนทำงานบ้าน
            แม่บ้านทำงานบ้าน
            ทำงานที่บ้าน
            ทำงานได้ดีไหม
            ไลฟ์สไตล์
            text editor
            code editor
            มี office ไหม
            """)
    void lookalikeWords_areNotPersonas(String message) {
        assertThat(parser.parse(message.strip()).persona()).isEqualTo(Persona.NONE);
    }

    // หลาย persona ในข้อความเดียว -> ไม่เดาว่าแบบไหนหลัก (เดิมเลือกนักตัดต่อเงียบ ๆ)
    @Test
    void multiplePersonas_areReportedAsConflict_withoutPickingOne() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โปรแกรมเมอร์ที่ตัดต่อวิดีโอด้วย โน้ตบุ๊ค");

        assertThat(result.persona()).isEqualTo(Persona.NONE);
        assertThat(result.conflictingPersonas()).containsExactly(Persona.PROGRAMMER, Persona.VIDEO_EDITOR);
        assertThat(result.category()).isEqualTo("Notebook");
    }

    @Test
    void influencerAndVideoEditor_isAlsoAConflict() {
        assertThat(parser.parse("โน้ตบุ๊กทำคอนเทนต์ ตัดต่อคลิป").conflictingPersonas())
                .containsExactly(Persona.VIDEO_EDITOR, Persona.INFLUENCER);
    }

    @Test
    void samePersonaMentionedTwice_isNotAConflict() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊กโปรแกรมเมอร์ ไว้เขียนโค้ด");

        assertThat(result.persona()).isEqualTo(Persona.PROGRAMMER);
        assertThat(result.conflictingPersonas()).isEmpty();
    }

    @Test
    void personaCombinesWithBudgetTierAndExplicitPrice() {
        RecommendationQueryParser.ParsedQuery tier = parser.parse("โน้ตบุ๊คประหยัดสำหรับโปรแกรมเมอร์");
        assertThat(tier.persona()).isEqualTo(Persona.PROGRAMMER);
        assertThat(tier.priceTier()).isEqualTo(PriceTier.BUDGET);

        RecommendationQueryParser.ParsedQuery price = parser.parse("โน้ตบุ๊คตัดต่อวิดีโอ งบ 40000");
        assertThat(price.persona()).isEqualTo(Persona.VIDEO_EDITOR);
        assertThat(price.maxPrice()).isEqualByComparingTo("40000");
    }

    @Test
    void personaAloneIsNotEnoughToUnderstand() {
        assertThat(parser.parse("อยากได้ของสำหรับโปรแกรมเมอร์").isUnderstood()).isFalse();
    }

    @Test
    void tierWithoutCategoryData_keepsTierButNoPriceFilter() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("ลำโพงราคาประหยัด");

        assertThat(result.priceTier()).isEqualTo(PriceTier.BUDGET);
        assertThat(result.maxPrice()).isNull();
    }

    // ---- หลายแบรนด์ในข้อความเดียว ----

    // เดิมเลือก ACER (ตัวแรกตามลำดับตัวอักษร) เงียบ ๆ แล้ว ASUS หายไป
    @Test
    void twoCatalogBrands_areReportedAsConflict_withoutPickingOne() {
        when(productRepository.findAllDistinctBrands()).thenReturn(List.of("ACER", "ASUS", "HP", "Lenovo"));

        RecommendationQueryParser.ParsedQuery result = parser.parse("เปรียบเทียบโน้ตบุ๊ก asus กับ acer ว่าอันไหนดีกว่า");

        assertThat(result.brand()).isNull();
        assertThat(result.conflictingBrands()).containsExactly("ACER", "ASUS");
        assertThat(result.unknownBrand()).isNull();
        assertThat(result.category()).isEqualTo("Notebook");
    }

    @Test
    void singleBrand_isStillUsedAsFilter() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("อยากได้ asus งบ 20000");

        assertThat(result.brand()).isEqualTo("ASUS");
        assertThat(result.conflictingBrands()).isEmpty();
    }

    // แบรนด์เดียวกันที่ DB เก็บต่างตัวพิมพ์ ("Why"/"WHY") หรือพิมพ์ซ้ำ ไม่นับเป็นหลายแบรนด์
    @Test
    void sameBrandInDifferentCase_isOneBrand() {
        when(productRepository.findAllDistinctBrands()).thenReturn(List.of("ASUS", "Why", "WHY"));

        RecommendationQueryParser.ParsedQuery result = parser.parse("หูฟัง why ของ WHY");

        assertThat(result.brand()).isEqualTo("Why");
        assertThat(result.conflictingBrands()).isEmpty();
    }

    // ชื่อแบรนด์ที่อยู่ข้างในชื่อแบรนด์อื่นที่ยาวกว่า ไม่นับซ้ำ
    @Test
    void brandInsideLongerBrandName_isNotAConflict() {
        when(productRepository.findAllDistinctBrands()).thenReturn(List.of("ASUS", "ASUS ROG"));

        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊ก asus rog");

        assertThat(result.brand()).isEqualTo("ASUS ROG");
        assertThat(result.conflictingBrands()).isEmpty();
    }

    // ---- ข้อความถามต่อ: คุณสมบัติที่ยังกรองไม่ได้ / ขอราคาเทียบกับผลก่อนหน้า ----

    // ข้อความจริงที่เจอปัญหา — parser ต้องได้งบ 2000 ไม่มีหมวด (หมวดมาจาก context ใน RecommendationContextResolver)
    @Test
    void originalFollowUpMessage_hasBudgetNoCategory_andFlagsSpecAsUnsupported() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("ของบไม่เกิน 2000 สเปคดีๆ");

        assertThat(result.category()).isNull();
        assertThat(result.maxPrice()).isEqualByComparingTo("2000");
        assertThat(result.unsupportedFeatures()).containsExactly("สเปคดี");
        assertThat(result.priceTier()).isEqualTo(PriceTier.NONE);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            ขอสเปกแรงๆ                    | สเปคดี
            high spec notebook           | สเปคดี
            """)
    void unsupportedFeatures_areDetected(String message, String feature) {
        assertThat(parser.parse(message).unsupportedFeatures()).containsExactly(feature);
    }

    // คุณสมบัติที่จัดอันดับได้ (ProductFeature) — ไม่ใช่ "ยังกรองไม่ได้" อีกแล้ว
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            หูฟังเกมมิ่งงบ 1,500            | GAMING
            คีย์บอร์ดเกมมิ่ง                 | GAMING
            ขอแบบไร้สาย งบไม่เกิน 2000     | WIRELESS
            หูฟังไร้สาย                     | WIRELESS
            wireless mouse                 | WIRELESS
            ลำโพงบลูทูธ                     | BLUETOOTH
            หูฟังตัดเสียงรบกวน               | NOISE_CANCELLING
            headphone anc                  | NOISE_CANCELLING
            เมาส์ไร้สายเงียบ                  | WIRELESS,SILENT
            โน้ตบุ๊กทำงานเบา ๆ งบ 20,000     | OFFICE
            คีย์บอร์ดแมคคานิคอลไฟ rgb         | MECHANICAL,RGB
            เมาส์น้ำหนักเบา                   | LIGHTWEIGHT
            """)
    void rankableFeatures_areDetected(String message, String features) {
        RecommendationQueryParser.ParsedQuery result = parser.parse(message);
        assertThat(result.features()).extracting(Enum::name).containsExactly(features.split(","));
        assertThat(result.unsupportedFeatures()).isEmpty();
    }

    // "ทำงานเบา ๆ" = งานเบา ไม่ใช่น้ำหนักเบา — "เบา" เดี่ยว ๆ ไม่นับเป็นคุณสมบัติน้ำหนักเบา
    @Test
    void lightWork_isNotLightweight() {
        assertThat(parser.parse("โน้ตบุ๊กทำงานเบา ๆ").features()).doesNotContain(ProductFeature.LIGHTWEIGHT);
    }

    // "หูฟังไร้สาย" เป็นคำพ้องของหมวด — ได้หมวดหูฟังเหมือนเดิม และได้คุณสมบัติไร้สายด้วย
    @Test
    void wirelessSynonym_stillMapsToHeadphone() {
        assertThat(parser.parse("หูฟังไร้สาย").category()).isEqualTo("Headphone");
    }

    // ทุกคำรู้จัก = ไม่ถาม AI สำรอง; มีคำที่กฎไม่รู้จัก = ถาม
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            หูฟังเกมมิ่งงบ 1,500                         | false
            แนะนำเมาส์ไร้สายเงียบ ๆ หน่อยครับ              | false
            โน้ตบุ๊ค asus งบไม่เกิน 20000 บาท              | false
            คีย์บอร์ดราคาถูก                              | false
            หูฟังไว้ฟังเพลงคลาสสิกตอนนั่งรถไฟ               | true
            เมาส์สำหรับมือเล็ก                            | true
            """)
    void unknownWords_detection(String message, boolean unknown) {
        assertThat(parser.parse(message).hasUnknownWords()).isEqualTo(unknown);
    }

    @Test
    void noUnsupportedFeatures_inOrdinaryRequests() {
        assertThat(parser.parse("ช่วยแนะนำหูฟังที่น่าใช้หน่อย").unsupportedFeatures()).isEmpty();
        assertThat(parser.parse("โน้ตบุ๊ค งบ 20000").unsupportedFeatures()).isEmpty();
        // "anc" ต้องเป็นทั้งคำ
        assertThat(parser.parse("หูฟัง ancestor").features()).isEmpty();
    }

    @Test
    void unsupportedFeatureAlone_isNotUnderstoodByItself() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("ขอสเปคดีๆ");

        assertThat(result.isUnderstood()).isFalse();
        assertThat(result.unsupportedFeatures()).containsExactly("สเปคดี");
    }

    @Test
    void cheaperThanBefore_isRelativePrice_notBudgetTier() {
        RecommendationQueryParser.ParsedQuery plain = parser.parse("ขอถูกกว่านี้");
        RecommendationQueryParser.ParsedQuery withTierWord = parser.parse("ขอราคาถูกกว่านี้"); // มี "ราคาถูก" อยู่ข้างใน

        assertThat(plain.relativePrice()).isTrue();
        assertThat(withTierWord.relativePrice()).isTrue();
        assertThat(withTierWord.priceTier()).isEqualTo(PriceTier.NONE);
        assertThat(withTierWord.maxPrice()).isNull();
    }

    // พิมพ์ตัวเลขมาด้วยแล้ว = ไม่ต้องเดา ใช้ตัวเลขนั้นเลย
    @Test
    void relativeWordWithExplicitBudget_usesTheNumber() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("ขอถูกกว่านี้ งบไม่เกิน 1500");

        assertThat(result.relativePrice()).isFalse();
        assertThat(result.maxPrice()).isEqualByComparingTo("1500");
    }

    @Test
    void cheapTierWord_isStillBudgetTier() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("หูฟังราคาถูก");

        assertThat(result.relativePrice()).isFalse();
        assertThat(result.priceTier()).isEqualTo(PriceTier.BUDGET);
    }

    // ===== สเปค (SpecQuery) =====

    @Test
    void ramMoreThan16_isASpec_notAPrice() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("ขอดูโน๊ตบุ๊ค RAM เกิน 16");

        assertThat(result.category()).isEqualTo("Notebook");
        assertThat(result.specs()).extracting(SpecQuery.Constraint::key, SpecQuery.Constraint::op, SpecQuery.Constraint::number)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("ram", SpecQuery.Op.GT, 16.0));
        assertThat(result.minPrice()).isNull();
        assertThat(result.maxPrice()).isNull();
    }

    @Test
    void specWithAtMost_doesNotBecomeBudget_butRealBudgetStillWorks() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("โน้ตบุ๊ค ram ไม่เกิน 16 งบ 30000");

        assertThat(result.specs()).extracting(SpecQuery.Constraint::key).containsExactly("ram");
        assertThat(result.maxPrice()).isEqualByComparingTo("30000");
    }

    @Test
    void monitorSpecs_withoutBudget() {
        RecommendationQueryParser.ParsedQuery result = parser.parse("จอ 27 นิ้ว 144hz");

        assertThat(result.category()).isEqualTo("Monitor");
        assertThat(result.specs()).extracting(SpecQuery.Constraint::key).containsExactlyInAnyOrder("screenInch", "refresh");
        assertThat(result.maxPrice()).isNull();
        assertThat(result.minPrice()).isNull();
    }

    @Test
    void specPhrases_areNotUnknownWords() {
        assertThat(parser.parse("โน้ตบุ๊ค ram 16gb ssd 512gb").hasUnknownWords()).isFalse();
    }
}
