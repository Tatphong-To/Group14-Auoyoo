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
    public record Item(Long id, String type, String source, String title, Integer productId, String category,
                       String time, Instant createdAt) {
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
}
