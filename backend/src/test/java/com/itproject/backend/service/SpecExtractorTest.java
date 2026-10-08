package com.itproject.backend.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

/** ข้อความในเคสทดสอบคัดมาจาก products.specification / product_name จริงใน DB (ตรวจ 2026-09-28) */
class SpecExtractorTest {

    // ---- RAM ----

    @ParameterizedTest(name = "{1} GB <- {0}")
    @CsvSource(delimiter = '¦', textBlock = """
            AMD Ryzen 5 7533HS | 16GB (16GBx1) DDR5 4800 | 512GB PCIe Gen4 NVMe SSD | Nvidia GeForce RTX 4050 6GB GDDR6      ¦ 16
            AMD Ryzen 5 7530U / 16GB DDR4 3200 / 512GB PCIe M.2 SSD / 15.6" FHD (1920 x 1080) 120Hz                          ¦ 16
            AMD Ryzen 3 30 | 8GB LPDDR5 5500 (On Board) | 512GB PCIe 4.0 M.2 SSD                                               ¦ 8
            16.0 inch | Intel Core Ultra 5 325 | 16GB | 512GB SSD M.2 | Intel Graphics | Windows 11 Home                      ¦ 16
            16.0 inch | AMD Ryzen AI 7 450 | 16GB | 1TB SSD M.2 | NVIDIA GeForce RTX 5060 | Windows 11 Home                  ¦ 16
            Intel Core i5-14400F | MB chipset: Intel H610 | RAM: 16GB DDR4-3200 | SSD M.2: 512GB | Graphic: NVIDIA GeForce RTX 5050 ¦ 16
            AMD Ryzen 7 7800X3D | MB chipset: AMD B850 | RAM: 32GB DDR5-6000 | SSD M.2: 1TB | Graphic: Not Included          ¦ 32
            Intel Core Intel Core i3-1215U / 8GB Soldered DDR4-3200 / 256GB SSD M.2 2242 / Windows 11 Home                     ¦ 8
            AMD Ryzen 7 250 | 16GB SODIMM DDR5 5600 | 512GB PCIe 4/NVMe M.2 SSD | Nvidia GeForce RTX 5050 8GB                ¦ 16
            14.0 inch / Intel Core Ultra 5 325 (AI PC) / 32GB LPCAMM2 LPDDR5X / 512GB SSD / Integrated Graphics / Win 11 Pro   ¦ 32
            14.0 inch / Intel Ultra 7 255H (AI) / 32GB LPDDR5X / 512GB SSD / Integrated Graphics / Win 11                      ¦ 32
            CPU : Intel Core i3-7020U RAM : 4GB DDR4 STORAGE : 1 TB DISPLAY : 15.6 inch HD VGA : Intel HD Graphics 620          ¦ 4
            AMD Ryzen AI MAX+ 392 | 32GB LPDDR5X 8533 | 512GB PCIe M.2 SSD | AMD Radeon 8060S Graphics (Integrated)            ¦ 32
            Intel Core i7-13620H | 16GB RAM | 1TB SSD                                                                           ¦ 16
            AMD Ryzen 7 7730U | 8GB (1x8GB) DDR4 3200 | 256GB PCIe NVMe M.2 SSD | 15.6" FHD (1920x1080) IPS                    ¦ 8
            AMD Ryzen 5 150 | 16GB (1x16GB) DDR5 | 1TB PCIe 4 NVMe M.2 SSD | Nvidia GeForce RTX 3050 6GB                       ¦ 16
            Intel Core Ultra 9 290HX Plus | 32GB (16GBx2) CSODIMM DDR5 6400 | 1TB PCIe 4/NVMe M.2 SSD                           ¦ 32
            Intel alder lake i3-N305 / 16GB LPDD4X 3733MHz / 512GB SSD / 14.1" FHD IPS / Intel UHD Graphics                     ¦ 16
            """)
    void extractsRamFromEveryFormatSeenInDb(String spec, int expectedGb) {
        assertThat(SpecExtractor.extract("NOTEBOOK", spec.strip()).ramGb()).isEqualTo(expectedGb);
    }

    @Test
    void ramKitWithBulletSpec_fallsBackToProductName() {
        SpecExtractor.ProductSpec spec = SpecExtractor.extract(
                "32GB (16GBx2) DDR4 3600MHz RAM (หน่วยความจำ) G.SKILL TRIDENT Z NEO",
                "• 32GB (16GBx2) • DDR4 • 3600 MHz • CL18 • Optimized for AMD Ryzen");

        assertThat(spec.ramGb()).isEqualTo(32);
    }

    @Test
    void vramAndStorageAreNotMistakenForRam() {
        assertThat(SpecExtractor.extract("VGA (การ์ดแสดงผล) MSI GEFORCE RTX 5060 8G SHADOW 2X OC - 8GB GDDR7",
                "8GB GDDR7 / PCIe 5.0 / 1x HDMI / 3x DP").ramGb()).isNull();
        assertThat(SpecExtractor.extract("SSD", "512GB PCIe Gen4 NVMe / 1TB SATA").ramGb()).isNull();
    }

    @Test
    void jibComputerSetReadsSpecFromProductNameAndSkipsVram() {
        String boilerplate = "• สามารถปรับเปลี่ยนอุปกรณ์ได้ตามที่ต้องการ • ทุกเซ็ตที่กำหนด จัดส่งฟรีภายใน 4 ชั่วโมง "
                + "*เฉพาะกรุงเทพฯ และปริมณฑล • อุปกรณ์คอมพิวเตอร์เสียภายใน 30 วัน นับจากวันซื้อ";

        SpecExtractor.ProductSpec spec = SpecExtractor.extract(
                "COMPUTER SET JIB ZARUKON-6908014 RYZEN7 9800X3D / RTX5070TI 16GB / X870 / 32GB DDR5 / M.2 1TB", boilerplate);

        assertThat(spec.ramGb()).isEqualTo(32); // ไม่ใช่ 16 ของ VRAM
        assertThat(spec.gpuTier()).isEqualTo(5);
    }

    @Test
    void noSpecInformation_returnsUnknownRamAndNoGpu() {
        SpecExtractor.ProductSpec spec = SpecExtractor.extract("COMPUTER SET JIBJIB-XXX",
                "• สามารถปรับเปลี่ยนอุปกรณ์ได้ตามที่ต้องการ • ทุกเซ็ตที่กำหนด จัดส่งฟรีภายใน 4 ชั่วโมง");

        assertThat(spec.ramGb()).isNull();
        assertThat(spec.gpuTier()).isEqualTo(SpecExtractor.NO_DISCRETE_GPU);
        assertThat(SpecExtractor.extract(null, null)).isEqualTo(new SpecExtractor.ProductSpec(null, 0));
    }

    // ---- GPU ----

    @ParameterizedTest(name = "tier {1} <- {0}")
    @CsvSource(delimiter = '¦', textBlock = """
            Nvidia GeForce RTX 3050 6GB GDDR6               ¦ 1
            NVIDIA GeForce RTX 3050                         ¦ 1
            POWERCOLOR FIGHTER AMD RADEON RX 6500 XT 4GB     ¦ 1
            Nvidia GeForce RTX 4050 6GB GDDR6               ¦ 2
            NVIDIA GeForce RTX 5050                         ¦ 2
            ASUS DUAL RADEON RX 7600 EVO OC EDITION 8GB     ¦ 2
            NVIDIA GeForce RTX 5060                         ¦ 3
            RTX5060 8GB                                     ¦ 3
            SAPPHIRE PURE AMD RADEON RX 9060 XT - 16GB      ¦ 3
            RX9060XT 16GB                                   ¦ 3
            GALAX GEFORCE RTX 5060 TI 1-CLICK OC WHITE      ¦ 4
            RTX5060TI 16GB                                  ¦ 4
            ASUS DUAL GEFORCE RTX 5070 12GB GDDR7           ¦ 4
            RTX 5070 Ti 12GB GDDR7                          ¦ 5
            RTX5070TI 16GB                                  ¦ 5
            NVIDIA GeForce RTX 5080 16GB                    ¦ 5
            ASUS ROG ASTRAL GEFORCE RTX 5090 32GB           ¦ 5
            LEADTEK NVIDIA RTX PRO 6000 BLACKWELL           ¦ 5
            GIGABYTE RADEON RX 9070 XT GAMING OC 16G        ¦ 5
            """)
    void mapsGpuModelsToTiers(String text, int expectedTier) {
        assertThat(SpecExtractor.extract("", text.strip()).gpuTier()).isEqualTo(expectedTier);
    }

    @Test
    void spacingAndCaseDoNotMatter() {
        assertThat(SpecExtractor.gpuTier("RTX5060")).isEqualTo(SpecExtractor.gpuTier("RTX 5060"))
                .isEqualTo(SpecExtractor.gpuTier("rtx 5060")).isEqualTo(3);
        assertThat(SpecExtractor.gpuTier("RTX 5060 Ti")).isEqualTo(SpecExtractor.gpuTier("RTX5060TI")).isEqualTo(4);
    }

    @Test
    void integratedGraphicsAreTierZero() {
        assertThat(SpecExtractor.gpuTier("AMD Radeon 610M Graphics (Integrated)")).isZero();
        assertThat(SpecExtractor.gpuTier("Intel Graphics")).isZero();
        assertThat(SpecExtractor.gpuTier("AMD Radeon 8060S Graphics (Integrated)")).isZero();
        assertThat(SpecExtractor.gpuTier("Intel Core Ultra X7 358H / Intel Arc B390")).isZero();
        assertThat(SpecExtractor.gpuTier("Graphic: Not Included")).isZero();
    }

    @Test
    void notebookSpecWithBothIntegratedAndDiscrete_usesDiscrete() {
        assertThat(SpecExtractor.gpuTier("Intel UHD Graphics / NVIDIA GeForce RTX 4050 6GB")).isEqualTo(2);
    }

    @Test
    void unknownDiscreteModelIsLowestTier_butLookalikesAreIgnored() {
        assertThat(SpecExtractor.gpuTier("NVIDIA GeForce RTX 2050 4GB")).isEqualTo(1);
        assertThat(SpecExtractor.gpuTier("SSD CRUCIAL MX500 1TB SATA")).isZero();
        assertThat(SpecExtractor.gpuTier("CPU AMD RYZEN 7 9800X3D")).isZero();
    }
}
