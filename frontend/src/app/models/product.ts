export interface Product {
  id: number;
  category: string;
  brand?: string;
  productName: string;
  specification?: string;
  priceMin?: number;
  priceMax?: number;
  url: string;
  image?: string;
  source?: string;
}

// รูปแบบ Page<T> ที่ Spring Data ส่งกลับมาให้อัตโนมัติ
export interface PageResponse<T> {
  content: T[];
  totalPages: number;
  totalElements: number;
  number: number; // หน้าปัจจุบัน (เริ่มจาก 0)
  size: number;
}
