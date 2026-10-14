package com.itproject.backend.service;

import com.itproject.backend.dto.CompareTableResponse;
import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.exception.InvalidRecommendationRequestException;
import com.itproject.backend.exception.ProductNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CompareServiceTest {

    private ProductService productService;
    private CompareService service;

    // ลิงก์ร้านปลอม — ห้ามใช้ลิงก์ร้านค้าจริงในเทสต์
    private static ProductResponse product(int id, String category, String brand, String name, String spec, int min, int max) {
        return new ProductResponse(id, category, brand, name, spec, BigDecimal.valueOf(min), BigDecimal.valueOf(max),
                "https://shop.example.invalid/" + id, null, "JIB");
    }

    @BeforeEach
    void setUp() {
        productService = mock(ProductService.class);
        CategoryService categoryService = mock(CategoryService.class);
        when(categoryService.menuGroupsByProductCategory()).thenReturn(Map.of(
                "Computer Hardware", new CategoryService.MenuGroup("Computer Hardware", "ฮาร์ดแวร์คอมพิวเตอร์"),
                "Mouse", new CategoryService.MenuGroup("Mouse", "เมาส์")));
        service = new CompareService(productService, categoryService);
    }

    private CompareTableResponse.Row row(CompareTableResponse t, String key) {
        return t.rows().stream().filter(r -> r.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void gpuTable_priceBrandCategory_bestValues() {
        when(productService.compareProducts(List.of(1, 2))).thenReturn(List.of(
                product(1, "Computer Hardware", "GALAX", "VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 - 8GB GDDR7",
                        "• หน่วยความจำ : 8GB GDDR7 • คอนเน็กเตอร์สำหรับจอภาพ : 3 x DisplayPort, 1 x HDMI", 14800, 14800),
                product(2, "Computer Hardware", "Unknown", "VGA (การ์ดแสดงผล) XYZ RADEON RX 9060 XT - 16GB GDDR6",
                        "16GB GDDR6 | 2 x HDMI", 15900, 16500)));

        CompareTableResponse t = service.table(List.of(1, 2));

        assertThat(row(t, "price").values()).containsExactly("฿14,800", "฿15,900 – ฿16,500");
        assertThat(row(t, "price").best()).containsExactly(0);
        assertThat(row(t, "brand").values()).containsExactly("GALAX", "ไม่ระบุแบรนด์");
        assertThat(row(t, "category").values()).containsExactly("ฮาร์ดแวร์คอมพิวเตอร์", "ฮาร์ดแวร์คอมพิวเตอร์");
        assertThat(row(t, "vram").values()).containsExactly("8 GB", "16 GB");
        assertThat(row(t, "vram").best()).containsExactly(1);
        // ชิปเซ็ตเป็นข้อความ เทียบมากน้อยไม่ได้
        assertThat(row(t, "gpuChip").best()).isEmpty();
        assertThat(t.products().get(0).kindLabel()).isEqualTo("การ์ดจอ");
        assertThat(t.sameKind()).isTrue();
        assertThat(t.cheapestIds()).containsExactly(1);
        // ไม่มีแถวสเปกซ้ำแบบเดิม ("สเปกเต็ม" / "สเปก #1")
        assertThat(t.rows()).extracting(CompareTableResponse.Row::key).doesNotContain("specification").noneMatch(k -> k.startsWith("spec_#"));
        // แถวที่ไม่มีข้อมูลเลยไม่แสดง
        assertThat(t.rows()).extracting(CompareTableResponse.Row::key).doesNotContain("boost");
    }

    @Test
    void equalValues_noHighlight_andEqualPrices_noCheapest() {
        when(productService.compareProducts(List.of(1, 2))).thenReturn(List.of(
                product(1, "Mouse", "A", "MOUSE A", "1000 DPI", 500, 500),
                product(2, "Mouse", "B", "MOUSE B", "1000 DPI", 500, 500)));
        CompareTableResponse t = service.table(List.of(1, 2));
        assertThat(row(t, "dpi").best()).isEmpty();
        assertThat(row(t, "price").best()).isEmpty();
        assertThat(t.cheapestIds()).isEmpty();
    }

    @Test
    void differentKinds_notSameKind() {
        when(productService.compareProducts(List.of(1, 2))).thenReturn(List.of(
                product(1, "Mouse", "A", "MOUSE A", "1000 DPI", 500, 500),
                product(2, "Computer Hardware", "B", "VGA (การ์ดแสดงผล) B RTX 5060 - 8GB GDDR7", "", 9000, 9000)));
        CompareTableResponse t = service.table(List.of(1, 2));
        assertThat(t.sameKind()).isFalse();
        assertThat(row(t, "dpi").values()).containsExactly("1,000 DPI", null);
    }

    @Test
    void extraRows_onlyWhenSharedByTwoProducts() {
        when(productService.compareProducts(List.of(1, 2))).thenReturn(List.of(
                product(1, "Mouse", "A", "MOUSE A", "Battery : 500 mAh | Color : Black", 500, 500),
                product(2, "Mouse", "B", "MOUSE B", "Battery : 300 mAh", 600, 600)));
        CompareTableResponse t = service.table(List.of(1, 2));
        assertThat(t.rows()).extracting(CompareTableResponse.Row::label).contains("Battery").doesNotContain("Color");
    }

    @Test
    void missingProduct_404Message() {
        when(productService.compareProducts(List.of(1, 9))).thenReturn(List.of(product(1, "Mouse", "A", "MOUSE A", "", 1, 1)));
        assertThatThrownBy(() -> service.table(List.of(1, 9))).isInstanceOf(ProductNotFoundException.class).hasMessageContaining("9");
    }

    @Test
    void normalizeIds_dedupeAndLimit() {
        assertThat(CompareService.normalizeIds(Arrays.asList(2, 2, null, 3), 4)).containsExactly(2, 3);
        assertThatThrownBy(() -> CompareService.normalizeIds(List.of(1, 2, 3, 4, 5), 4)).isInstanceOf(InvalidRecommendationRequestException.class);
        assertThatThrownBy(() -> CompareService.normalizeIds(List.of(), 4)).isInstanceOf(InvalidRecommendationRequestException.class);
    }
}
