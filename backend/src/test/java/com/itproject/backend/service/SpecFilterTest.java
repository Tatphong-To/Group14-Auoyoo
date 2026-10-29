package com.itproject.backend.service;

import com.itproject.backend.dto.ProductResponse;
import com.itproject.backend.llm.SpecQuery;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** กรองสินค้าด้วยค่าสเปคจริงที่ SpecFields อ่านได้ (ข้อความสเปครูปแบบเดียวกับข้อมูลร้าน ไม่มี DB) */
class SpecFilterTest {

    private static ProductResponse product(int id, String category, String name, String spec) {
        BigDecimal p = new BigDecimal("20000");
        return new ProductResponse(id, category, "Brand", name, spec, p, p, null, null, null);
    }

    private static final ProductResponse NB_8GB = product(1, "Notebook", "Notebook Asus Vivobook 17 X1704MA",
            "17.3 inch / Intel Core 5 320 (AI) / 8GB DDR5 / 512GB SSD / Integrated Graphics / Win 11 / Office 2024");
    private static final ProductResponse NB_16GB = product(2, "Notebook", "NOTEBOOK (โน้ตบุ๊ค) LENOVO LEGION 5 15IAX11",
            "Intel Core Ultra 7 251HX | 16GB DDR5 5600 SODIMM | 1TB PCIe 4.0x4 M.2 SSD | 15.3\" WQXGA (2560 x 1600) OLED 165Hz"
                    + " | Nvidia GeForce RTX 5060 8GB GDDR7 | Windows 11 Home");
    private static final ProductResponse NB_32GB = product(3, "Notebook", "Notebook MSI Katana 15",
            "15.6 inch / Intel Core i7-13620H / 32GB DDR5 / 1TB SSD / GeForce RTX 4060 8GB / Win 11 Home");
    private static final ProductResponse NB_NO_SPEC = product(4, "Notebook", "Notebook Unknown Model", null);
    private static final List<ProductResponse> NOTEBOOKS = List.of(NB_8GB, NB_16GB, NB_32GB, NB_NO_SPEC);

    private static SpecFilter.Outcome filter(List<ProductResponse> products, String message, String category) {
        return SpecFilter.apply(products, SpecQuery.extract(message.toLowerCase(Locale.ROOT), category).constraints());
    }

    @Test
    void ramMoreThan16_keepsOnly32GB_andCountsUnreadable() {
        SpecFilter.Outcome o = filter(NOTEBOOKS, "โน้ตบุ๊ค ram เกิน 16", "Notebook");
        assertThat(o.matched()).containsExactly(NB_32GB);
        assertThat(o.unreadable()).isEqualTo(1); // รุ่นที่ไม่มีสเปค
        assertThat(o.unsupported()).isEmpty();
    }

    @Test
    void ramAtLeast16_keeps16And32GB() {
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค แรม 16gb ขึ้นไป", "Notebook").matched()).containsExactly(NB_16GB, NB_32GB);
    }

    @Test
    void ramAtMost8_keeps8GBOnly() {
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค ram ไม่เกิน 8", "Notebook").matched()).containsExactly(NB_8GB);
    }

    @Test
    void gpuModel_matchesThatModelOnly() {
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค rtx 4060", "Notebook").matched()).containsExactly(NB_32GB);
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊คการ์ดจอแยก", "Notebook").matched()).containsExactly(NB_16GB, NB_32GB);
    }

    @Test
    void cpuFamily() {
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค i7", "Notebook").matched()).containsExactly(NB_32GB);
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค core ultra 7", "Notebook").matched()).containsExactly(NB_16GB);
    }

    @Test
    void storageAtLeast1TB() {
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค ssd 1tb", "Notebook").matched()).containsExactly(NB_16GB, NB_32GB);
    }

    @Test
    void notebookScreenSizeAndRefresh_areReadFromScreenText() {
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค จอ 17 นิ้ว", "Notebook").matched()).containsExactly(NB_8GB);
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค 144hz", "Notebook").matched()).containsExactly(NB_16GB);
    }

    @Test
    void severalSpecs_mustAllMatch() {
        assertThat(filter(NOTEBOOKS, "โน้ตบุ๊ค ram 16 ขึ้นไป rtx 5060 oled", "Notebook").matched()).containsExactly(NB_16GB);
    }

    @Test
    void specThatNoProductCanBeRead_isReportedInsteadOfEmptyingTheResult() {
        // DPI ไม่ใช่หัวข้อของโน้ตบุ๊ค -> ไม่ใช้กรอง (ไม่ทำให้ผลว่าง) และแจ้งว่าหมวดนี้กรองหัวข้อนี้ไม่ได้
        SpecFilter.Outcome o = filter(NOTEBOOKS, "โน้ตบุ๊ค dpi 16000", "Notebook");
        assertThat(o.unsupported()).extracting(SpecQuery.Constraint::key).containsExactly("dpi");
        assertThat(o.applied()).isEmpty();
        assertThat(o.matched()).containsExactlyElementsOf(NOTEBOOKS);
    }

    @Test
    void monitorSizeAndPanel() {
        ProductResponse m27ips = product(10, "Monitor", "MONITOR (จอมอนิเตอร์) A 27\"",
                "Size : 27 inch | Panel : IPS | Resolution : 1920 x 1080 | Refresh Rate : 180Hz | Response Time : 1ms");
        ProductResponse m24va = product(11, "Monitor", "MONITOR (จอมอนิเตอร์) B 24\"",
                "Size : 23.8 inch | Panel : VA | Resolution : 1920 x 1080 | Refresh Rate : 100Hz | Response Time : 4ms");
        List<ProductResponse> monitors = List.of(m27ips, m24va);
        assertThat(filter(monitors, "จอ 27 นิ้ว", "Monitor").matched()).containsExactly(m27ips);
        assertThat(filter(monitors, "จอ 144hz ขึ้นไป", "Monitor").matched()).containsExactly(m27ips);
        assertThat(filter(monitors, "จอ ips", "Monitor").matched()).containsExactly(m27ips);
        assertThat(filter(monitors, "จอ 24 นิ้ว", "Monitor").matched()).containsExactly(m24va);
    }

    @Test
    void hardwareCategory_otherKindsAreSkipped_notCountedAsUnreadable() {
        ProductResponse ram = product(20, "Computer Hardware", "RAM (แรมพีซี) KINGSTON FURY BEAST 32GB (16GBx2) DDR5 6000", "DDR5 / 6000MHz / CL30");
        ProductResponse gpu = product(21, "Computer Hardware", "VGA SAPPHIRE RADEON RX 9060XT PURE GAMING OC - 16GB GDDR6",
                "16GB / GDDR6 / 128-bit / PCIe5.0 / 2xHDMI / 1xDp / 1xPower(8 pin)");
        SpecFilter.Outcome o = filter(List.of(ram, gpu), "แรม 32gb", "Computer Hardware");
        assertThat(o.matched()).containsExactly(ram);
        assertThat(o.unreadable()).isZero();
        assertThat(filter(List.of(ram, gpu), "การ์ดจอ 16gb", "Computer Hardware").matched()).containsExactly(gpu);
    }

    @Test
    void noConstraints_returnsInputUnchanged() {
        SpecFilter.Outcome o = SpecFilter.apply(NOTEBOOKS, List.of());
        assertThat(o.matched()).isSameAs(NOTEBOOKS);
    }
}
