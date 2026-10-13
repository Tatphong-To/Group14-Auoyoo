import { isStoreUrl, STORE_HOSTS } from '../app/config/store-hosts';

/**
 * Guard ทั้งชุดเทสต์: ห้ามมีเทสต์ไหนโหลดรูป/ข้อมูลจากเว็บร้านค้า (jib.co.th, advice.co.th, bnn.in.th)
 *
 * ชั้นที่ 1 — karma.conf.js ใส่ Content-Security-Policy ให้หน้าเทสต์: รูป/HTTP จากโดเมนอื่นถูก browser บล็อก
 *            ก่อนออกเน็ต แล้วยิง event "securitypolicyviolation"
 * ชั้นที่ 2 — afterEach ระดับบนสุดด้านล่างนี้ (Jasmine ใช้กับ "ทุก" เทสต์ทุกไฟล์) ตรวจ event เหล่านั้น
 *            + รายการไฟล์ที่ browser โหลดจริง (Resource Timing) ถ้าเจอโดเมนร้านค้า -> เทสต์นั้น fail ทันที
 */
const blockedUrls: string[] = [];
document.addEventListener('securitypolicyviolation', event => blockedUrls.push(event.blockedURI));

function storeHits(): string[] {
  const loaded = performance.getEntriesByType('resource').map(entry => entry.name);
  performance.clearResourceTimings();
  const blocked = blockedUrls.splice(0);
  return [...new Set([...blocked, ...loaded].filter(isStoreUrl))];
}

afterEach(() => {
  const hits = storeHits();
  if (hits.length) {
    fail(`เทสต์นี้พยายามโหลดจากเว็บร้านค้า (ห้ามระหว่างพัฒนา/ทดสอบ): ${hits.join(', ')}`);
  }
});

describe('store-domain guard', () => {
  it('รู้จักโดเมนร้านค้าทั้ง 3 ร้าน รวม subdomain', () => {
    expect(STORE_HOSTS).toEqual(['jib.co.th', 'advice.co.th', 'bnn.in.th']);
    expect(isStoreUrl('https://www.jib.co.th/img_master/product/medium/x.jpg')).toBeTrue();
    expect(isStoreUrl('https://img.advice.co.th/cdn-cgi/image/x.jpg')).toBeTrue();
    expect(isStoreUrl('https://media-cdn.bnn.in.th/1/x.jpg')).toBeTrue();
    expect(isStoreUrl('/images/mockups/notebook.svg')).toBeFalse();
    expect(isStoreUrl('https://notjib.co.th.example.com/x.jpg')).toBeFalse();
  });

  it('หน้าเทสต์บล็อกรูปจากโดเมนภายนอก (CSP ทำงาน) — ทดสอบด้วยโดเมนปลอม ไม่แตะเว็บร้านค้าจริง', async () => {
    const fakeRemote = 'https://images.example.invalid/guard-check.png';
    const violation = new Promise<string>(resolve => {
      const onViolation = (event: SecurityPolicyViolationEvent) => {
        document.removeEventListener('securitypolicyviolation', onViolation);
        resolve(event.blockedURI);
      };
      document.addEventListener('securitypolicyviolation', onViolation);
    });

    const img = new Image();
    img.src = fakeRemote;

    expect(await violation).toBe(fakeRemote);
  });
});
