import { PageSeo } from './seo.service';

/** title/description ของแต่ละหน้า (SeoService ตั้งให้ทุกครั้งที่เปลี่ยนหน้า) — หน้าสินค้า/หมวดตาม slug ตั้งเองหลังโหลดข้อมูล */
export const HOME_SEO: PageSeo = {
  title: 'AuoYoo - แนะนำและเปรียบเทียบอุปกรณ์ไอที',
  description: 'รวมโน้ตบุ๊ก คอมพิวเตอร์ จอ หูฟัง ลำโพง คีย์บอร์ด เมาส์ และอุปกรณ์ไอทีจาก JIB, Advice และ Banana IT '
    + 'เปรียบเทียบราคาและสเปกในที่เดียว พร้อม AI ช่วยแนะนำสินค้าที่เหมาะกับคุณ',
  canonicalPath: '/'
};

export const CATEGORY_INDEX_SEO: PageSeo = {
  title: 'หมวดหมู่สินค้าไอที แนะนำและเปรียบเทียบ | AuoYoo',
  description: 'เลือกดูสินค้าไอทีตามหมวด โน้ตบุ๊ก จอมอนิเตอร์ ฮาร์ดแวร์ หูฟัง ลำโพง คีย์บอร์ด เมาส์ ปริ้นเตอร์ '
    + 'กรองตามแบรนด์และงบประมาณ เปรียบเทียบราคาจากหลายร้านได้ทันที',
  canonicalPath: '/category'
};
