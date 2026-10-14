package com.itproject.backend.service;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** ตัวอย่างสเปกตามรูปแบบจริงของแต่ละร้าน (คัดลอกรูปแบบจาก DB ไม่เรียกร้านจริง) */
class SpecFieldsTest {

    private static Map<String, String> values(SpecFields.Result r) {
        Map<String, String> out = new LinkedHashMap<>();
        r.fields().forEach(f -> out.put(f.key(), f.value()));
        return out;
    }

    @Test
    void notebookAdvice_slashSeparated() {
        SpecFields.Result r = SpecFields.of("Notebook", "Notebook Asus Vivobook 17 X1704MA-AU536WA (Quiet Blue)",
                "17.3 inch / Intel Core 5 320 (AI) / 8GB DDR5 / 512GB SSD / Integrated Graphics / Win 11 / Office 2024 + MS 365 Basic (1Y)");
        Map<String, String> v = values(r);
        assertThat(r.kind()).isEqualTo("Notebook");
        assertThat(v).containsEntry("cpu", "Intel Core 5 320").containsEntry("ram", "8 GB DDR5").containsEntry("ssd", "512 GB")
                .containsEntry("screen", "17.3 นิ้ว").containsEntry("os", "Windows 11");
        // ไม่มีน้ำหนักในข้อมูล -> null (ไม่เดา)
        assertThat(v.get("weight")).isNull();
        assertThat(r.fields().stream().filter(f -> f.key().equals("ram")).findFirst().orElseThrow().number()).isEqualTo(8.0);
    }

    @Test
    void notebookJib_pipeSeparated() {
        Map<String, String> v = values(SpecFields.of("Notebook", "NOTEBOOK (โน้ตบุ๊ค) LENOVO LEGION 5 15IAX11 - GLACIER WHITE",
                "Intel Core Ultra 7 251HX | 16GB DDR5 5600 SODIMM | 1TB PCIe 4.0x4 M.2 SSD | 15.3\" WQXGA (2560 x 1600) OLED 165Hz"
                        + " | Nvidia GeForce RTX 5060 8GB GDDR7 | Windows 11 Home"));
        assertThat(v).containsEntry("cpu", "Intel Core Ultra 7 251HX").containsEntry("ram", "16 GB DDR5").containsEntry("ssd", "1 TB")
                .containsEntry("gpu", "Nvidia GeForce RTX 5060 8GB GDDR7").containsEntry("os", "Windows 11 Home");
        assertThat(v.get("screen")).startsWith("15.3\" WQXGA");
    }

    @Test
    void gpuJib_bulletPairsAfterMarketingText() {
        SpecFields.Result r = SpecFields.of("Computer Hardware", "VGA (การ์ดแสดงผล) GALAX GEFORCE RTX 5060 1-CLICK OC V2 - 8GB GDDR7",
                "Galax GeForce RTX 5060 คือการ์ดจอรุ่นใหม่ ... • กราฟิกส์เอนจิน : GeForce RTX 5060 • หน่วยความจำ : 8GB GDDR7"
                        + " • คอนเน็กเตอร์สำหรับจอภาพ : 3 x DisplayPort, 1 x HDMI");
        assertThat(r.kind()).isEqualTo(SpecFields.GPU);
        assertThat(values(r)).containsEntry("gpuChip", "GeForce RTX 5060").containsEntry("vram", "8 GB")
                .containsEntry("vramType", "GDDR7").containsEntry("ports", "3x DisplayPort, 1x HDMI");
    }

    @Test
    void gpuAdvice_shortPortNotation() {
        Map<String, String> v = values(SpecFields.of("Computer Hardware", "VGA SAPPHIRE RADEON RX 9060XT PURE GAMING OC - 16GB GDDR6",
                "16GB / GDDR6 / 128-bit / PCIe5.0 / 2xHDMI / 1xDp / 1xPower(8 pin)"));
        assertThat(v).containsEntry("gpuChip", "Radeon RX 9060 XT").containsEntry("vram", "16 GB")
                .containsEntry("ports", "2x HDMI, 1x DisplayPort");
    }

    @Test
    void mouseJib_pairsKeepSlashValues() {
        Map<String, String> v = values(SpecFields.of("Mouse", "WIRELESS MOUSE (เมาส์ไร้สาย) ASUS PROART MOUSE MD301 - BLACK",
                "Resolution : Up to 8,000 DPI | Connectivity : Wired USB / 2.4 GHz / Bluetooth | Sensor : Optical"
                        + " | Polling Rate : Up to 1,000Hz | Number of Buttons : 6 Programmable Buttons"));
        assertThat(v).containsEntry("dpi", "8,000 DPI").containsEntry("connection", "Bluetooth / Wireless 2.4GHz / มีสาย")
                .containsEntry("sensor", "Optical").containsEntry("polling", "1,000 Hz").containsEntry("buttons", "6 ปุ่ม");
    }

    @Test
    void mouseBanana_sensorResolutionIsDpiNotSensor() {
        SpecFields.Result r = SpecFields.of("Mouse", "เมาส์ไร้สาย Anitech Dual Function W242",
                "Wireless technology : Wireless 2.4G / Bluetooth | Sensor Resolution : Up to 4,800 DPI | Buttons : 6 Buttons"
                        + " | Battery : 500 mAh | Warranty : 2 Years");
        Map<String, String> v = values(r);
        assertThat(v).containsEntry("dpi", "4,800 DPI").containsEntry("warranty", "2 ปี");
        assertThat(v.get("sensor")).isNull();
        assertThat(r.extraPairs()).extracting(SpecFields.Pair::key).containsExactly("Battery");
    }

    @Test
    void headphone_encIsNotAnc_andBluetoothNotDuplicated() {
        Map<String, String> v = values(SpecFields.of("Headphone", "หูฟังไร้สาย VT VT9603BT-Mono",
                "Bluetooth Headset | Bluetooth | Environmental Noise Cancelling | 21 hours talk time | Black | 2 Years"));
        assertThat(v).containsEntry("connection", "Bluetooth").containsEntry("battery", "21 ชั่วโมง").containsEntry("warranty", "2 ปี");
        assertThat(v.get("anc")).isNull();
    }

    @Test
    void headphoneAdvice_pairsInsideSlashList() {
        SpecFields.Result r = SpecFields.of("Headphone", "Wireless Headset BASEUS (BASS 35) Twilight Grey",
                "Bluetooth 5.3 / Frequency Response : 20-20KHz / Playing time: up to 50 hours");
        assertThat(values(r)).containsEntry("battery", "50 ชั่วโมง").containsEntry("connection", "Bluetooth");
        assertThat(r.extraPairs()).extracting(SpecFields.Pair::key).contains("Frequency Response");
    }

    @Test
    void kindFromNamePrefix() {
        assertThat(SpecFields.kindOf("Computer Hardware", "CPU (ซีพียู) AMD RYZEN 5 7500F")).isEqualTo(SpecFields.CPU);
        assertThat(SpecFields.kindOf("Computer Hardware", "16GB DDR5 6000MHz RAM (แรมพีซี) PATRIOT VIPER")).isEqualTo(SpecFields.RAM);
        assertThat(SpecFields.kindOf("Computer Hardware", "MAINBOARD (1700) GIGABYTE B760M H DDR4")).isEqualTo(SpecFields.MAINBOARD);
        assertThat(SpecFields.kindOf("Computer Hardware", "POWER SUPPLY (อุปกรณ์จ่ายไฟ) COOLER MASTER MWE 650")).isEqualTo(SpecFields.PSU);
        assertThat(SpecFields.kindOf("Computer / PC", "x")).isEqualTo("Computer Set");
    }

    @Test
    void ramAndCpuNumbers() {
        Map<String, String> ram = values(SpecFields.of("Computer Hardware", "RAM DDR5(5600) 32GB (16GBX2) KINGSTON FURY BEAST",
                "DDR5 / Bus 5600 / PC5 44800 / 32GB (16GBX2) / CL40 / Intel XMP"));
        assertThat(ram).containsEntry("capacity", "32 GB (16GB x 2)").containsEntry("ramType", "DDR5")
                .containsEntry("bus", "5600 MHz").containsEntry("latency", "CL40");
        Map<String, String> cpu = values(SpecFields.of("Computer Hardware",
                "CPU (ซีพียู) AMD RYZEN 7 9800X3D - 8C 16T 4.7-5.2GHz 96MB AMD SOCKET AM5", ""));
        assertThat(cpu).containsEntry("cores", "8 คอร์ / 16 เธรด").containsEntry("clock", "4.7–5.2 GHz")
                .containsEntry("socket", "AM5").containsEntry("cache", "96 MB");
    }

    @Test
    void emptySpec_noGuessing() {
        SpecFields.Result r = SpecFields.of("Mouse", "MOUSE (เมาส์) X", null);
        assertThat(r.fields()).allSatisfy(f -> assertThat(f.value()).isNull());
    }
}
