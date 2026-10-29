package com.itproject.backend.controller;

import com.itproject.backend.dto.HistoryDtos;
import com.itproject.backend.service.UserActivityService;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * ประวัติการค้นหา/เข้าชม (หน้า /history) — ทุก endpoint ต้องล็อกอิน (SecurityConfig: anyRequest().authenticated())
 * และอ่าน/ลบได้เฉพาะของผู้ใช้ปัจจุบัน; วันที่ทั้งหมดเป็นเวลาไทย
 * การค้นหาผ่าน AI ถูกบันทึกที่ RecommendationController เอง (ไม่ผ่าน endpoint นี้)
 */
@RestController
@RequestMapping("/api/history")
public class HistoryController {

    private final UserActivityService activityService;

    public HistoryController(UserActivityService activityService) {
        this.activityService = activityService;
    }

    /** รายการของวันที่เลือก — type = all | search | view */
    @GetMapping
    public HistoryDtos.Day day(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                               @RequestParam(required = false, defaultValue = "all") String type) {
        return activityService.day(date, type);
    }

    /** กราฟวิเคราะห์ย้อนหลัง range (7 | 30) วัน นับถึงวันที่เลือก */
    @GetMapping("/summary")
    public HistoryDtos.Summary summary(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                       @RequestParam(defaultValue = "7") int range) {
        return activityService.summary(date, range);
    }

    /** วันในเดือนที่มีประวัติ (month = yyyy-MM) */
    @GetMapping("/days")
    public List<LocalDate> days(@RequestParam @DateTimeFormat(pattern = "yyyy-MM") YearMonth month) {
        return activityService.activeDays(month);
    }

    /** บทสนทนากับ AI ที่บันทึกไว้ (อ่านอย่างเดียว) — แชทของคนอื่นตอบ 404 */
    @GetMapping("/chats/{id}")
    public HistoryDtos.Chat chat(@PathVariable Long id) {
        return activityService.chat(id);
    }

    @PostMapping("/searches")
    public ResponseEntity<Void> recordSearch(@Valid @RequestBody HistoryDtos.RecordSearch request) {
        activityService.recordCategorySearch(request.query());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/views")
    public ResponseEntity<Void> recordView(@Valid @RequestBody HistoryDtos.RecordView request) {
        activityService.recordView(request.productId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/compares")
    public ResponseEntity<Void> recordCompare(@Valid @RequestBody HistoryDtos.RecordCompare request) {
        activityService.recordCompare(request.productIds());
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        activityService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping
    public ResponseEntity<Void> deleteAll() {
        activityService.deleteAll();
        return ResponseEntity.noContent().build();
    }
}
