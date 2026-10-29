package com.itproject.backend.llm;

import com.itproject.backend.llm.SpecQuery.Constraint;
import com.itproject.backend.llm.SpecQuery.Op;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/** อ่านเงื่อนไขสเปคจากข้อความ (ไม่มี DB/Spring) */
class SpecQueryTest {

    private static List<Constraint> specs(String message, String category) {
        return SpecQuery.extract(message.toLowerCase(Locale.ROOT), category).constraints();
    }

    private static Constraint only(String message, String category, String key) {
        List<Constraint> list = specs(message, category).stream().filter(c -> c.key().equals(key)).toList();
        assertThat(list).as("เงื่อนไข %s จาก \"%s\"", key, message).hasSize(1);
        return list.get(0);
    }

    // ===== ตัวเลข: คำเปรียบเทียบ =====

    @Test
    void ramMoreThan16_isStrictlyGreater() {
        Constraint c = only("ขอดูโน๊ตบุ๊ค RAM เกิน 16", "Notebook", "ram");
        assertThat(c.op()).isEqualTo(Op.GT);
        assertThat(c.number()).isEqualTo(16.0);
        assertThat(c.display()).isEqualTo("RAM มากกว่า 16 GB");
    }

    @Test
    void comparatorWords_mapToOperators() {
        assertThat(only("แรม 16gb ขึ้นไป", "Notebook", "ram").op()).isEqualTo(Op.GE);
        assertThat(only("ram อย่างน้อย 32 gb", "Notebook", "ram").op()).isEqualTo(Op.GE);
        assertThat(only("ram ไม่เกิน 16", "Notebook", "ram").op()).isEqualTo(Op.LE);
        assertThat(only("ram น้อยกว่า 16", "Notebook", "ram").op()).isEqualTo(Op.LT);
        // ไม่มีคำเปรียบเทียบ: สเปคที่ยิ่งมากยิ่งดี = อย่างน้อย
        assertThat(only("ram 16", "Notebook", "ram").op()).isEqualTo(Op.GE);
    }

    @Test
    void specNumbers_areRemovedBeforeBudgetParsing() {
        SpecQuery.Extracted e = SpecQuery.extract("โน้ตบุ๊ค ram ไม่เกิน 16 งบ 30000", "Notebook");
        assertThat(e.remainingText()).doesNotContain("16").doesNotContain("ไม่เกิน").contains("งบ 30000");
    }

    // ===== โน้ตบุ๊ค / คอมเซ็ต =====

    @Test
    void storageInTb_isConvertedToGb() {
        Constraint c = only("ssd 1tb", "Notebook", "ssd");
        assertThat(c.op()).isEqualTo(Op.GE);
        assertThat(c.number()).isEqualTo(1000.0);
        assertThat(c.display()).isEqualTo("ความจุ SSD อย่างน้อย 1 TB");
    }

    @Test
    void bareCapacity_smallIsRam_largeIsStorage() {
        List<Constraint> list = specs("โน้ตบุ๊ค 16gb 512gb", "Notebook");
        assertThat(list).extracting(Constraint::key, Constraint::number)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("ram", 16.0), org.assertj.core.groups.Tuple.tuple("ssd", 512.0));
    }

    @Test
    void gbAfterGraphicsCard_isVramNotRam() {
        List<Constraint> list = specs("โน้ตบุ๊ค rtx 4060 8gb", "Notebook");
        assertThat(list).extracting(Constraint::key).containsExactlyInAnyOrder("vram", "gpu");
        assertThat(list.stream().filter(c -> c.key().equals("gpu")).findFirst().orElseThrow().valuePattern()).contains("rtx").contains("4060");
    }

    @Test
    void cpuNames() {
        assertThat(only("โน้ตบุ๊ค i7", "Notebook", "cpu").valuePattern()).contains("i7");
        assertThat(only("โน้ตบุ๊ค core ultra 7", "Notebook", "cpu").valuePattern()).contains("ultra");
        assertThat(only("โน้ตบุ๊ค ryzen 7", "Notebook", "cpu").valuePattern()).contains("ryzen");
    }

    @Test
    void notebookWeight_inKg_isStoredInGrams() {
        Constraint c = only("โน้ตบุ๊ค หนักไม่เกิน 1.5 กก.", "Notebook", "weight");
        assertThat(c.op()).isEqualTo(Op.LE);
        assertThat(c.number()).isEqualTo(1500.0);
    }

    // ===== จอมอนิเตอร์ =====

    @Test
    void monitorSizeRefreshPanelResolution() {
        List<Constraint> list = specs("จอ 27 นิ้ว 144hz ขึ้นไป ips 4k", "Monitor");
        Constraint size = list.stream().filter(c -> c.key().equals("screenInch")).findFirst().orElseThrow();
        assertThat(size.op()).isEqualTo(Op.EQ);
        assertThat(size.number()).isEqualTo(27.0);
        assertThat(size.tolerance()).isEqualTo(0.5);
        Constraint hz = list.stream().filter(c -> c.key().equals("refresh")).findFirst().orElseThrow();
        assertThat(hz.op()).isEqualTo(Op.GE);
        assertThat(hz.number()).isEqualTo(144.0);
        assertThat(list).extracting(Constraint::key).contains("panel", "resolution");
    }

    @Test
    void moneyWithK_isNotAResolution() {
        assertThat(specs("จอ งบ 5k", "Monitor")).isEmpty();
        assertThat(specs("จอ 4k บาท", "Monitor")).isEmpty();
    }

    // ===== เมาส์ / คีย์บอร์ด / หูฟัง / ลำโพง / ปริ้นเตอร์ =====

    @Test
    void mouseHz_isPollingRate_notRefreshRate() {
        List<Constraint> list = specs("เมาส์ dpi อย่างน้อย 16000 1000hz", "Mouse");
        assertThat(list).extracting(Constraint::key).containsExactlyInAnyOrder("dpi", "polling");
        assertThat(list.stream().filter(c -> c.key().equals("dpi")).findFirst().orElseThrow().number()).isEqualTo(16000.0);
    }

    @Test
    void keyboardLayoutAndSwitch() {
        List<Constraint> list = specs("คีย์บอร์ด tkl สวิตช์แดง", "Keyboard");
        assertThat(list).extracting(Constraint::key).containsExactlyInAnyOrder("layout", "switch");
    }

    @Test
    void headphoneBatteryAndType() {
        List<Constraint> list = specs("หูฟัง แบต 30 ชั่วโมงขึ้นไป over-ear", "Headphone");
        Constraint battery = list.stream().filter(c -> c.key().equals("battery")).findFirst().orElseThrow();
        assertThat(battery.op()).isEqualTo(Op.GE);
        assertThat(battery.number()).isEqualTo(30.0);
        assertThat(list).extracting(Constraint::key).contains("type");
    }

    @Test
    void speakerWaterproofLevel() {
        Constraint c = only("ลำโพง ipx7", "Speaker", "ipx");
        assertThat(c.op()).isEqualTo(Op.GE);
        assertThat(c.number()).isEqualTo(7.0);
    }

    @Test
    void printerTypeWifiAndFunctions() {
        List<Constraint> list = specs("ปริ้นเตอร์เลเซอร์ wifi สแกนได้", "Printer");
        assertThat(list).extracting(Constraint::key).containsExactlyInAnyOrder("printerType", "wifi", "functions");
    }

    // ===== ชิ้นส่วนคอมพิวเตอร์ =====

    @Test
    void computerHardwareSpecs() {
        assertThat(specs("แรม ddr5 cl30 บัส 6000", "Computer Hardware")).extracting(Constraint::key)
                .containsExactlyInAnyOrder("ramType", "latency", "bus");
        assertThat(specs("psu 750w 80 plus gold full modular", "Computer Hardware")).extracting(Constraint::key)
                .containsExactlyInAnyOrder("watt", "efficiency", "modular");
        // "nvme" กับ "pcie 4" เป็นเงื่อนไขชนิดไดรฟ์ 2 ข้อ (ค่า "M.2 NVMe PCIe 4.0" ต้องมีทั้งคู่)
        assertThat(specs("ssd nvme pcie 4 อ่าน 7000 mb/s", "Computer Hardware")).extracting(Constraint::key)
                .containsExactlyInAnyOrder("driveType", "driveType", "read");
    }

    // ===== ไม่มีสเปค =====

    @Test
    void plainBudgetQuestion_hasNoSpecs() {
        SpecQuery.Extracted e = SpecQuery.extract("หูฟัง งบ 2000", "Headphone");
        assertThat(e.constraints()).isEmpty();
        assertThat(e.remainingText()).isEqualTo("หูฟัง งบ 2000");
    }
}
