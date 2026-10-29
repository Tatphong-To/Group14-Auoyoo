package com.itproject.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** request/response ของหน้า /history */
public final class HistoryDtos {

    private HistoryDtos() {
    }

    /**
     * 1 แถวในรายการฝั่งซ้าย
     * @param title คำค้น (SEARCH) หรือชื่อสินค้า (VIEW)
     * @param time  เวลาไทย "HH:mm"
     */
    /**
     * @param compareIds    รหัสสินค้าที่เปรียบเทียบ (source COMPARE) — ลิงก์กลับไปหน้าเปรียบเทียบ; รายการอื่นเป็น null
     * @param detail        ชื่อสินค้าที่เปรียบเทียบ คั่นด้วย " / " (source COMPARE); รายการอื่นเป็น null
     * @param chatId        แชท AI ที่เก็บบทสนทนาไว้ (เปิดอ่านได้) — คำถามในแชทเดียวกันวันเดียวกันรวมเป็นรายการนี้รายการเดียว;
     *                      null = ไม่มีบทสนทนา (ไม่ได้มาจากแชท / บันทึกก่อนมีฟีเจอร์นี้)
     * @param questionCount จำนวนคำถามของแชทนี้ในวันนั้น (title = คำถามแรก); รายการที่ไม่ใช่แชทเป็น null
     */
    public record Item(Long id, String type, String source, String title, Integer productId, String category,
                       String time, Instant createdAt, List<Integer> compareIds, String detail,
                       Long chatId, Integer questionCount) {
    }

    /** ข้อความ 1 รายการของแชทที่อ่านย้อนหลัง — role = "user" | "bot"; products = สินค้า ณ ตอนตอบ (ไม่มี = รายการว่าง) */
    public record ChatMessage(String role, String text, List<ProductResponse> products, Instant createdAt) {
    }

    /** แชท AI ที่บันทึกไว้ (อ่านอย่างเดียว) */
    public record Chat(Long id, Instant startedAt, Instant updatedAt, List<ChatMessage> messages) {
    }

    public record Day(LocalDate date, List<Item> items) {
    }

    /** 1 ชิ้นของกราฟวงแหวน — percent เป็นจำนวนเต็มที่รวมกันได้ 100 พอดี */
    public record Slice(String key, String label, long count, int percent) {
    }

    /**
     * ผลวิเคราะห์ช่วง from..to (รวมทั้งสองวัน)
     * @param categories   หมวดที่สนใจ (ค้นหา + เข้าชม) มากสุด 4 หมวด + "อื่น ๆ"
     * @param priceRanges  ช่วงราคา เฉพาะช่วงที่มีข้อมูล เรียงจากถูกไปแพง
     */
    public record Summary(LocalDate from, LocalDate to, int rangeDays,
                          long categoryTotal, List<Slice> categories,
                          long priceTotal, List<Slice> priceRanges) {
    }

    public record RecordSearch(@NotBlank @Size(max = 500) String query) {
    }

    public record RecordView(@NotNull Integer productId) {
    }

    public record RecordCompare(@NotNull @Size(min = 2, max = 5) List<Integer> productIds) {
    }
}
