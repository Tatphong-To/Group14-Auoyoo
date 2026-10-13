import { storeDisplayName, storeLinkLabel } from './stores';

describe('stores', () => {
  it('แปลง source ใน DB เป็นชื่อร้านที่ชัดเจน', () => {
    expect(storeLinkLabel('JIB')).toBe('ดูที่ร้าน JIB');
    expect(storeLinkLabel('Advice')).toBe('ดูที่ร้าน Advice');
    expect(storeLinkLabel('Banana')).toBe('ดูที่ร้าน Banana IT');
    expect(storeDisplayName(' banana ')).toBe('Banana IT');
  });

  it('ร้านที่ไม่รู้จัก -> ข้อความกลาง', () => {
    expect(storeDisplayName('Shopee')).toBeNull();
    expect(storeLinkLabel(undefined)).toBe('ดูที่ร้านค้าต้นทาง');
  });
});
