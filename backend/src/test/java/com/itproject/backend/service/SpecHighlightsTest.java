package com.itproject.backend.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** ข้อความตัวอย่างจากสเปกจริงของ 3 ร้าน (Advice คั่น /, Banana คั่น |, JIB เป็นย่อหน้า/ชื่อตัวใหญ่) */
class SpecHighlightsTest {

    @Test
    void notebook_storage_ssdType_cpu() {
        assertThat(SpecHighlights.of("Notebook", "Notebook HP OmniBook 5 16-ag1024AU (Sky Blue)",
                "16.0 inch | AMD Ryzen AI 7 450 | 16GB | 1TB SSD M.2 | NVIDIA GeForce RTX 5060 | Windows 11 Home", "HP"))
                .containsExactly("1TB", "M.2 SSD", "AMD Ryzen AI 7");
        assertThat(SpecHighlights.of("Notebook", "Notebook Asus Vivobook",
                "15.6 inch / Intel Core 5 210H / 16GB DDR5 / 512GB SSD / Integrated Graphics / Win 11", "ASUS"))
                .containsExactly("512GB", "SSD", "Intel Core 5");
        assertThat(SpecHighlights.of("Notebook", "x",
                "Intel Core Ultra 9 290HX Plus | 32GB DDR5 6400 SO-DIMM | 2TB PCIe 4.0 M.2 SSD | 18\" 4K", "MSI"))
                .containsExactly("2TB", "M.2 SSD", "Intel Core Ultra 9");
    }

    @Test
    void mouse_dpi_buttons_connection() {
        assertThat(SpecHighlights.of("Mouse", "MOUSE WIRELESS NUBWO NMB036 PURPLE DARKBLUE (BLUETOOTH)",
                "USB Wireless 2.4GHz / 1600 DPI / 4 Buttons / Battery 1 x AA", "NUBWO"))
                .containsExactly("1600 DPI", "4 Buttons", "Wireless 2.4GHz");
        assertThat(SpecHighlights.of("Mouse", "x", "Wired | Optical | 1000 DPI | 3 Buttons | Interface USB | 1 Year", "x"))
                .containsExactly("1000 DPI", "3 Buttons", "มีสาย");
    }

    @Test
    void keyboard_model_keys_connection() {
        assertThat(SpecHighlights.of("Keyboard", "KEYBOARD WIRELESS LOGITECH MX KEYS S GRAPHITE (BLUETOOTH)",
                "Bluetooth 5.0 / USB Receiver / 108 Keys / EN / TH", "LOGITECH"))
                .containsExactly("MX KEYS S", "108 Keys", "Bluetooth 5.0");
        // JIB ไม่ระบุแบรนด์ -> คำแรกหลังประเภทสินค้าคือแบรนด์; ส่วนหลัง " - " ไม่ใช่ชื่อรุ่น
        assertThat(SpecHighlights.of("Keyboard", "KEYBOARD (คีย์บอร์ด) FANTECH MK894 MAXPOWER II - YELLOW SWITCH RGB EN/TH WHITE",
                "• Wired (USB) • RGB", "Unknown"))
                .first().isEqualTo("MK894");
    }

    @Test
    void otherCategories() {
        assertThat(SpecHighlights.of("Monitor", "x", "27.0 inch | 2560 x 1440 @ 300 Hz | 1.07 Billions | IPS", "x"))
                .containsExactly("27.0 นิ้ว", "2560x1440", "300Hz");
        assertThat(SpecHighlights.of("Headphone", "x", "True Wireless | Connector : Bluetooth 5.2 | Input Impedance : 32 ohm", "x"))
                .containsExactly("True Wireless", "Bluetooth 5.2");
        assertThat(SpecHighlights.of("Printer", "BROTHER DCP-T530DW + INK TANK", "Laser color | WiFi, USB 2.0 | Up to 600 x 2400 dpi", "x"))
                .containsExactly("Laser", "600x2400 dpi", "Wi-Fi");
        assertThat(SpecHighlights.of("Computer Set", "COMPUTER SET JIBJIB-001 I5-12400F / RTX5060TI 8GB / 16GB DDR4 / M.2 1TB", "", "Unknown"))
                .containsExactly("Intel Core i5", "16GB RAM", "1TB");
        assertThat(SpecHighlights.of("Computer Hardware", "VGA ZOTAC GEFORCE RTX 3060 TWIN EDGE - 12GB GDDR6", "", "Unknown"))
                .startsWith("RTX 3060", "12GB");
        assertThat(SpecHighlights.of("Mouse Pad", "MOUSE PAD (เมาส์แพด) FANTECH VIGIL MP806 [SPEED] (800 x 300 x 3mm)", "", "x"))
                .containsExactly("800x300 mm", "Speed");
    }

    @Test
    void missingSpecsAreSkipped_neverEmptyLabels_atMostThree() {
        assertThat(SpecHighlights.of("Mouse", "Wireless Mouse", "Optical technology in a wireless mouse.", "x")).isEmpty();
        assertThat(SpecHighlights.of("Unknown Category", "x", "1600 DPI", "x")).isEmpty();
        assertThat(SpecHighlights.of("Mouse", null, null, null)).isEmpty();
        assertThat(SpecHighlights.of("Computer Hardware", "RTX 4090 Intel Core i9 24GB DDR5 1000W ATX", "", "x")).hasSize(3);
    }
}
