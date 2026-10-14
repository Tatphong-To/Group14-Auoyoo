package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.entity.Product;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class BrandResolverTest {

    // ชื่อสินค้าตัวอย่างตามรูปแบบชื่อของ JIB/Advice ใน DB (ไม่เรียกร้านจริง)
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 1-CLICK OC V2 - 8GB GDDR7 | GALAX",
            "VGA (การ์ดแสดงผล) LEADTEK NVIDIA RTX A400 4GB GDDR6 | LEADTEK",
            "KEYBOARD (คีย์บอร์ด) FANTECH MK894 ATOM96 | FANTECH",
            "WIRELESS MOUSE (เมาส์ไร้สาย) RAZER NAGA V3 PRO - BLACK | RAZER",
            "KEYBOARD (คีย์บอร์ด) KEYCHRON K10 MAX | KEYCHRON",
            "POWER SUPPLY (อุปกรณ์จ่ายไฟ) COOLER MASTER MWE 650 BRONZE | COOLER MASTER",
            "KEYBOARD (คีย์บอร์ด) ROYAL KLUDGE RK61 | ROYAL KLUDGE",
            "RAM DDR5(5600) 32GB (16GBX2) KINGSTON FURY BEAST | KINGSTON",
            "16GB DDR5 6000MHz RAM (แรมพีซี) PATRIOT VIPER VENOM DDR5 - AMD EXPO INTEL XMP CL30 | PATRIOT",
            "BAG (กระเป๋า) MI CASUAL DAYPACK (ZJB4143GL) BLACK | XIAOMI",
            "MOUSE (เมาส์) NEXT GAMING M1 | NEXT",
            "CPU (ซีพียู) AMD RYZEN 5 7500F (SOCKET AM5) | AMD",
    })
    void findsBrandInName(String name, String brand) {
        assertThat(BrandResolver.fromName(name)).isEqualTo(brand);
    }

    @Test
    void ambiguousWordsCountOnlyAtTheStart() {
        // "NEXT" กลางชื่อไม่ใช่แบรนด์
        assertThat(BrandResolver.fromName("HEADPHONE (หูฟัง) FOO NEXT GEN")).isNull();
    }

    @Test
    void storeComputerSetsHaveNoBrand() {
        assertThat(BrandResolver.fromName("COMPUTER SET JIB MARU-2608092 RYZEN 7 9800X3D / B650 / 32GB DDR5")).isNull();
        assertThat(BrandResolver.fromName("คอมเซ็ต Advice : Computer Set AMD #A291 RYZEN 5 5600")).isNull();
    }

    @Test
    void notFoundKeepsUnknown() {
        assertThat(BrandResolver.resolve("Unknown", "SOUND CARD USB VIRTUAL 7.1")).isEqualTo("Unknown");
        assertThat(BrandResolver.resolve(null, null)).isNull();
    }

    @Test
    void storeBrandWins() {
        assertThat(BrandResolver.resolve("HP", "Notebook ASUS ...")).isEqualTo("HP");
    }

    @Test
    void productResponseUsesResolvedBrand() {
        Product p = new Product();
        p.setId(1);
        p.setBrand("Unknown");
        p.setProductName("VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 - 8GB GDDR7");
        assertThat(ProductResponse.from(p).getBrand()).isEqualTo("GALAX");
    }
}
