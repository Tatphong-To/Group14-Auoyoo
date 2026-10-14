package com.itproject.backend.dto;

import java.util.List;

/**
 * ตารางเปรียบเทียบสินค้า (หน้า /recommendations?ids=) — สเปกแยกเป็นหัวข้อจากข้อมูลใน DB แล้ว (SpecFields)
 *
 * @param products    สินค้าตามลำดับที่ขอ
 * @param rows        แถวของตาราง ค่าใน values เรียงตาม products (null = ไม่มีข้อมูล)
 * @param sameKind    สินค้าทุกชิ้นเป็นประเภทเดียวกัน (เทียบสเปกกันตรง ๆ ได้)
 * @param cheapestIds สินค้าที่ราคาถูกสุด (คำนวณจากราคาจริง ไม่ใช่ AI) — ว่างถ้ามีราคาไม่ถึง 2 ชิ้น
 */
public record CompareTableResponse(List<Product> products, List<Row> rows, boolean sameKind, List<Integer> cheapestIds) {

    /**
     * @param categoryLabel ชื่อหมวดภาษาไทยตามเมนูด้านข้างหน้าหมวดหมู่ (category_menu)
     * @param categoryKey   category_key ของเมนูนั้น (ทำลิงก์ไปหน้าหมวด)
     * @param kind          ประเภทที่ใช้แยกหัวข้อสเปก เช่น "Notebook", "GPU"
     * @param kindLabel     ชื่อประเภทภาษาไทย เช่น "การ์ดจอ"
     */
    public record Product(ProductResponse product, String categoryLabel, String categoryKey, String kind, String kindLabel) {
    }

    /**
     * @param group  "basic" (ราคา/แบรนด์/หมวด/ร้าน), "spec" (หัวข้อตามประเภท), "extra" (หัวข้อ "ชื่อ : ค่า" ที่สเปกเขียนไว้ตรงกันหลายชิ้น)
     * @param best   index ของสินค้าที่ค่าดีที่สุดในแถวนี้ (เฉพาะแถวตัวเลขที่เทียบได้ และค่าไม่เท่ากันหมด)
     */
    public record Row(String key, String label, String group, List<String> values, List<Integer> best) {
    }
}
