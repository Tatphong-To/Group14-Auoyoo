/**
 * ชื่อภาษาไทยของ products.category (ป้ายหมวดบนการ์ดสินค้า) — ให้ตรงกับชื่อหมวดย่อยใน category_menu / category_group
 * หมวดที่ไม่รู้จักแสดงชื่อเดิมจาก DB
 */
export const CATEGORY_LABELS: Record<string, string> = {
  'Notebook': 'โน้ตบุ๊ก',
  'Headphone': 'หูฟัง',
  'Speaker': 'ลำโพง',
  'Printer': 'เครื่องพิมพ์',
  'Accessories': 'อุปกรณ์เสริม',
  'Keyboard': 'คีย์บอร์ด',
  'Mouse': 'เมาส์',
  'Mouse Pad': 'แผ่นรองเมาส์',
  'Computer Hardware': 'ฮาร์ดแวร์คอมพิวเตอร์',
  'Monitor': 'จอมอนิเตอร์',
  'Computer Set': 'คอมพิวเตอร์เซ็ต',
  'Computer / PC': 'คอมพิวเตอร์เซ็ต',
  'Tablet': 'แท็บเล็ต'
};

export function categoryLabel(category: string | null | undefined): string {
  if (!category) return '';
  return CATEGORY_LABELS[category] ?? category;
}
