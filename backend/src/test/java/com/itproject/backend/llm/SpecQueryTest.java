package com.itproject.backend.llm;

import com.itproject.backend.llm.SpecQuery.Constraint;
import com.itproject.backend.llm.SpecQuery.Op;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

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

    // ===== regex ที่แก้ตาม SonarQube: ผลต้องเหมือนเดิมทุกกรณี และข้อความยาวผิดปกติต้องจบเร็ว =====

    /**
     * ความหมายของ regex เดิมก่อนแก้ — "(?s).*(rtx|gtx|\brx\b|\barc\b|การ์ดจอ|gpu|vram|\d{4}\s*(ti|super|xt)?)\s*$" (matches)
     * เขียนเป็นโค้ดธรรมดาไว้เทียบผล: ตัด whitespace ท้าย แล้วดูว่าลงท้ายด้วยอะไร
     * (\s = space/tab/ขึ้นบรรทัด/\x0B/\f/\r, \d = 0-9, \b ของ Java 21 = ขอบระหว่าง [A-Za-z0-9_] กับอย่างอื่น)
     */
    private static boolean oldGpuContext(String text) {
        String t = stripRegexWhitespace(text);
        for (String word : List.of("rtx", "gtx", "การ์ดจอ", "gpu", "vram")) {
            if (t.endsWith(word)) return true;
        }
        for (String word : List.of("rx", "arc")) {
            int start = t.length() - word.length();
            if (t.endsWith(word) && (start == 0 || !isRegexWordChar(t.charAt(start - 1)))) return true;
        }
        for (String suffix : List.of("ti", "super", "xt")) {
            if (t.endsWith(suffix) && endsWithFourDigits(stripRegexWhitespace(t.substring(0, t.length() - suffix.length())))) {
                return true;
            }
        }
        return endsWithFourDigits(t);
    }

    private static String stripRegexWhitespace(String s) {
        int end = s.length();
        while (end > 0 && " \t\n\u000B\f\r".indexOf(s.charAt(end - 1)) >= 0) end--;
        return s.substring(0, end);
    }

    private static boolean endsWithFourDigits(String s) {
        if (s.length() < 4) return false;
        for (int i = s.length() - 4; i < s.length(); i++) {
            if (s.charAt(i) < '0' || s.charAt(i) > '9') return false;
        }
        return true;
    }

    private static boolean isRegexWordChar(char c) {
        return c == '_' || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9');
    }

    private static final Pattern OLD_IPX = Pattern.compile("\\bip(?:x|[0-6x])?\\s?([4-8])(?!\\d)\\s*(?:ขึ้นไป)?", Pattern.CASE_INSENSITIVE);
    private static final Pattern NEW_IPX = Pattern.compile("\\bip[0-6x]?\\s?([4-8])(?!\\d)\\s*(?:ขึ้นไป)?", Pattern.CASE_INSENSITIVE);

    @Test
    void gpuContextPattern_givesTheSameAnswerAsTheOldRegexMeaning_onThousandsOfGeneratedTexts() {
        String[] tokens = {"rtx", "gtx", "rx", "arc", "การ์ดจอ", "gpu", "vram", "4060", "406", "40601", "ti", "super", "xt",
                "xtx", "brx", "arcade", " ", "  ", "\t", "\n", "x", "9", "-", "โน้ตบุ๊ค", "ram"};
        Random random = new Random(42);
        for (int n = 0; n < 20_000; n++) {
            StringBuilder s = new StringBuilder();
            for (int k = random.nextInt(7); k >= 0; k--) {
                s.append(tokens[random.nextInt(tokens.length)]);
            }
            String text = s.toString();
            assertThat(SpecQuery.GPU_CONTEXT_BEFORE.matcher(text).find())
                    .as("ข้อความ [%s]", text)
                    .isEqualTo(oldGpuContext(text));
        }
    }

    @Test
    void ipxPattern_findsTheSameMatchesAsTheOldRegex() {
        String[] samples = {"ipx7", "ipx 7", "ip67", "ip68 ขึ้นไป", "ip x4", "ipxx5", "ipx9", "ip7", "หูฟัง ipx4 กันน้ำ", "ip 6", "ipx70",
                "zip67", "IPX5", "ip54 ip67", "ipx", "ip55ขึ้นไป"};
        for (String s : samples) {
            var oldM = OLD_IPX.matcher(s);
            var newM = NEW_IPX.matcher(s);
            boolean oldFound;
            do {
                oldFound = oldM.find();
                assertThat(newM.find()).as(s).isEqualTo(oldFound);
                if (oldFound) {
                    assertThat(newM.group()).as(s).isEqualTo(oldM.group());
                    assertThat(newM.group(1)).as(s).isEqualTo(oldM.group(1));
                }
            } while (oldFound);
        }
        assertThat(specs("หูฟัง ipx7", "Headphone")).extracting(Constraint::key).contains("ipx");
    }

    @Test
    void gpuContextPattern_staysLinearOnAbnormallyLongText() {
        String spaces = " ".repeat(100_000);
        String digits = "1234 ".repeat(20_000);
        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> {
            assertThat(SpecQuery.GPU_CONTEXT_BEFORE.matcher("4060" + spaces).find()).isTrue();
            assertThat(SpecQuery.GPU_CONTEXT_BEFORE.matcher("4060" + spaces + "ti" + spaces).find()).isTrue();
            assertThat(SpecQuery.GPU_CONTEXT_BEFORE.matcher(digits + "x").find()).isFalse();
            assertThat(SpecQuery.GPU_CONTEXT_BEFORE.matcher(spaces + "x").find()).isFalse();
        });
    }

    /**
     * ข้อความจากผู้ใช้ถูกจำกัดที่ 300 ตัวอักษรก่อนถึง parser (RecommendationController / app.recommend.max-message-length)
     * — ข้อความประสงค์ร้ายยาวเท่าเพดานต้องเสร็จเร็วมาก และยาว 10 เท่าของเพดานก็ยังต้องเสร็จในเวลาที่รับได้
     * (regex อื่นใน SpecQuery ยังโตแบบกำลังสองกับข้อความยาวมาก ๆ — มีเพดานความยาวกันไว้)
     * กรณี 3,000 ตัวอักษรใช้ ~1.3 วินาทีบนเครื่องพัฒนา แต่ runner ของ GitHub Actions ช้ากว่า 2–3 เท่า (เคยเกิน 3 วินาที)
     * จึงให้ 10 วินาที — ยังจับ backtracking แบบระเบิดได้ ส่วนกรณีเพดานจริง (300) ยังบังคับ 1 วินาที
     */
    @Test
    void adversarialMessages_atAndBeyondTheLengthLimit_finishQuickly() {
        for (int[] limit : new int[][]{{300, 1}, {3_000, 10}}) {
            int length = limit[0];
            assertTimeoutPreemptively(Duration.ofSeconds(limit[1]), () -> {
                SpecQuery.extract("โน้ตบุ๊ค rtx 4060" + " ".repeat(length) + "8gb", "Notebook");
                SpecQuery.extract("โน้ตบุ๊ค " + "1234 ".repeat(length / 5) + "16gb", "Notebook");
                SpecQuery.extract("ram 16gb ".repeat(length / 9), "Notebook");
                SpecQuery.extract("ipx" + " ".repeat(length) + "7", "Headphone");
            }, "ข้อความยาว " + length + " ตัวอักษร");
        }
    }
}
