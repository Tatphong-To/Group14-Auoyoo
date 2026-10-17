/**
 * โดเมนของร้านค้าต้นทาง — เว็บเราลิงก์ไปหา (ปุ่ม "ดูที่ร้าน ...") และใช้ลิงก์รูปสินค้าของร้านเหล่านี้
 * เทสต์/สคริปต์ทดสอบห้ามโหลดอะไรจากโดเมนเหล่านี้ (ดู src/testing/store-domain-guard.spec.ts)
 */
export const STORE_HOSTS = ['jib.co.th', 'advice.co.th', 'bnn.in.th'] as const;

/** true ถ้า URL ชี้ไปโดเมนร้านค้า (รวม subdomain เช่น img.advice.co.th, media-cdn.bnn.in.th) */
export function isStoreUrl(url: string | null | undefined): boolean {
  if (!url) return false;
  let host: string;
  try {
    host = new URL(url, 'https://local.invalid').hostname.toLowerCase();
  } catch {
    return false;
  }
  return STORE_HOSTS.some(store => host === store || host.endsWith('.' + store));
}
