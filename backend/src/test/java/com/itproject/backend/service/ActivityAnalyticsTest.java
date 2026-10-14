package com.itproject.backend.service;

import com.itproject.backend.dto.HistoryDtos.Slice;
import com.itproject.backend.dto.ProductResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

class ActivityAnalyticsTest {

    private static final Function<String, String> LABEL = key -> switch (key) {
        case "Notebook" -> "โน้ตบุ๊ค";
        case "Keyboard" -> "คีย์บอร์ด";
        default -> key;
    };

    @Test
    void percentages_alwaysSumTo100_andGiveTheRemainderToTheLargestFraction() {
        assertThat(ActivityAnalytics.percentages(List.of(1L, 1L, 1L))).containsExactly(34, 33, 33);
        assertThat(ActivityAnalytics.percentages(List.of(2L, 1L, 1L))).containsExactly(50, 25, 25);
        assertThat(ActivityAnalytics.percentages(List.of(1L, 2L))).containsExactly(33, 67);
        assertThat(ActivityAnalytics.percentages(List.of(7L))).containsExactly(100);
        assertThat(ActivityAnalytics.percentages(List.of())).isEmpty();
        int[] odd = ActivityAnalytics.percentages(List.of(3L, 3L, 1L, 1L, 1L, 1L, 1L));
        assertThat(java.util.Arrays.stream(odd).sum()).isEqualTo(100);
    }

    @Test
    void categories_sortedByCount_withThaiLabels_andIgnoreMissingCategory() {
        List<String> rows = new ArrayList<>(Collections.nCopies(2, "Keyboard"));
        rows.addAll(Collections.nCopies(3, "Notebook"));
        rows.add(null);
        rows.add(" ");

        List<Slice> slices = ActivityAnalytics.categorySlices(rows, LABEL);

        assertThat(slices).containsExactly(
                new Slice("Notebook", "โน้ตบุ๊ค", 3, 60),
                new Slice("Keyboard", "คีย์บอร์ด", 2, 40));
    }

    @Test
    void categories_showAtMostFour_andGroupTheRestAsOther() {
        List<String> rows = new ArrayList<>();
        rows.addAll(Collections.nCopies(5, "A"));
        rows.addAll(Collections.nCopies(4, "B"));
        rows.addAll(Collections.nCopies(3, "C"));
        rows.addAll(Collections.nCopies(2, "D"));
        rows.add("E");
        rows.add("F");

        List<Slice> slices = ActivityAnalytics.categorySlices(rows, LABEL);

        assertThat(slices).extracting(Slice::key).containsExactly("A", "B", "C", "D", ActivityAnalytics.OTHER_KEY);
        assertThat(slices.get(4)).isEqualTo(new Slice("OTHER", "อื่น ๆ", 2, 12));
        assertThat(slices.stream().mapToInt(Slice::percent).sum()).isEqualTo(100);
    }

    @Test
    void priceRanges_upperBoundBelongsToTheLowerRange_andOnlyNonEmptyRangesAreReturned() {
        List<Slice> slices = ActivityAnalytics.priceSlices(java.util.Arrays.asList(
                new BigDecimal("9999"), new BigDecimal("10000"),       // ต่ำกว่า 10,000
                new BigDecimal("30000"), new BigDecimal("40000"),       // 20,000–40,000
                new BigDecimal("40000.01"),                             // มากกว่า 40,000
                null, BigDecimal.ZERO));                                // ไม่นับ

        assertThat(slices).containsExactly(
                new Slice("UNDER_10K", "ต่ำกว่า 10,000", 2, 40),
                new Slice("20K_40K", "20,000–40,000", 2, 40),
                new Slice("OVER_40K", "มากกว่า 40,000", 1, 20));
        assertThat(ActivityAnalytics.rangeIndex(new BigDecimal("20000"))).isEqualTo(1);
        assertThat(ActivityAnalytics.rangeIndex(new BigDecimal("20000.5"))).isEqualTo(2);
    }

    @Test
    void noData_givesNoSlices() {
        assertThat(ActivityAnalytics.categorySlices(List.of(), LABEL)).isEmpty();
        assertThat(ActivityAnalytics.priceSlices(List.of())).isEmpty();
    }

    // ----- กฎของ UserActivityService ที่ไม่แตะ DB -----

    @Test
    void budgetPoint_usesMidpointWhenBothBoundsElseTheOneGiven() {
        assertThat(UserActivityService.budgetPoint(new BigDecimal("20000"), new BigDecimal("30000"))).isEqualByComparingTo("25000");
        assertThat(UserActivityService.budgetPoint(null, new BigDecimal("30000"))).isEqualByComparingTo("30000");
        assertThat(UserActivityService.budgetPoint(new BigDecimal("5000"), null)).isEqualByComparingTo("5000");
        assertThat(UserActivityService.budgetPoint(null, null)).isNull();
    }

    @Test
    void majorityCategory_picksTheMostFrequent_tiesGoToTheFirstSeen() {
        assertThat(UserActivityService.majorityCategory(products("Mouse", "Keyboard", "Keyboard", "Mouse Pad"))).isEqualTo("Keyboard");
        assertThat(UserActivityService.majorityCategory(products("Mouse", "Keyboard"))).isEqualTo("Mouse");
        assertThat(UserActivityService.majorityCategory(List.of())).isNull();
        assertThat(UserActivityService.majorityCategory(null)).isNull();
    }

    @Test
    void normalise_trimsAndCollapsesSpaces() {
        assertThat(UserActivityService.normalise("  โน้ตบุ๊ก   เล่นเกม ")).isEqualTo("โน้ตบุ๊ก เล่นเกม");
        assertThat(UserActivityService.normalise("x".repeat(600))).hasSize(500);
    }

    private static List<ProductResponse> products(String... categories) {
        List<ProductResponse> out = new ArrayList<>();
        for (String c : categories) {
            ProductResponse p = new ProductResponse();
            p.setCategory(c);
            out.add(p);
        }
        return out;
    }
}
