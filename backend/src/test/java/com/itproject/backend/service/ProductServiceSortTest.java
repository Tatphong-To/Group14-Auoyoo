package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

/** หน้าดูสินค้าทั่วไป — เรียงตามราคาแล้วสินค้าไม่มีราคาต้องอยู่ท้ายเสมอ (ต้องมี DB เหมือน BackendApplicationTests) */
@SpringBootTest
class ProductServiceSortTest {

    @Autowired private ProductService productService;

    @Test
    void sortByPriceDesc_putsProductsWithoutPriceLast() {
        List<ProductResponse> products = hardwareSortedBy(Sort.Direction.DESC);

        assertUnpricedOnlyAtTheEnd(products);
        List<Double> priced = products.stream().filter(p -> p.getPriceMin() != null)
                .map(p -> p.getPriceMin().doubleValue()).toList();
        assertThat(priced).isSortedAccordingTo((a, b) -> Double.compare(b, a));
    }

    @Test
    void sortByPriceAsc_alsoKeepsProductsWithoutPriceLast() {
        assertUnpricedOnlyAtTheEnd(hardwareSortedBy(Sort.Direction.ASC));
    }

    private List<ProductResponse> hardwareSortedBy(Sort.Direction direction) {
        return productService.getProducts("Computer Hardware", null, null, null, null,
                PageRequest.of(0, 5000, Sort.by(direction, "priceMin"))).getContent();
    }

    private static void assertUnpricedOnlyAtTheEnd(List<ProductResponse> products) {
        int firstUnpriced = -1;
        int lastPriced = -1;
        for (int i = 0; i < products.size(); i++) {
            if (products.get(i).getPriceMin() == null) {
                firstUnpriced = firstUnpriced < 0 ? i : firstUnpriced;
            } else {
                lastPriced = i;
            }
        }
        assumeThat(firstUnpriced >= 0 && lastPriced >= 0).as("ต้องมีทั้งสินค้ามีราคาและไม่มีราคาในหมวดนี้").isTrue();
        assertThat(lastPriced)
                .as("สินค้ามีราคาตัวสุดท้ายต้องมาก่อนสินค้าไม่มีราคาตัวแรก (ไม่มีราคาอยู่ท้ายสุด)")
                .isLessThan(firstUnpriced);
    }
}
