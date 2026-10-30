import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { PRIVACY_LAST_UPDATED, PrivacyPolicyComponent } from './privacy-policy.component';
import { routes } from '../../app.routes';

describe('PrivacyPolicyComponent', () => {
  let fixture: ComponentFixture<PrivacyPolicyComponent>;
  let el: HTMLElement;

  const text = () => el.textContent!.replace(/\s+/g, ' ');

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PrivacyPolicyComponent],
      providers: [provideRouter([])]
    }).compileComponents();
    fixture = TestBed.createComponent(PrivacyPolicyComponent);
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  it('อยู่ที่ route /privacy และมี SEO ของตัวเอง', () => {
    const route = routes.find(r => r.path === 'privacy');
    expect(route?.component).toBe(PrivacyPolicyComponent);
    expect(route?.data?.['seo']?.title).toBe('นโยบายความเป็นส่วนตัว | AuoYoo');
  });

  it('มีหัวข้อครบตามที่ต้องการ และวันที่ปรับปรุงล่าสุด', () => {
    const headings = Array.from(el.querySelectorAll('h2')).map(h => h.textContent!.trim());
    expect(headings).toEqual([
      '1. ข้อมูลที่เราเก็บ',
      '2. วัตถุประสงค์ในการใช้ข้อมูล',
      '3. การเข้าสู่ระบบด้วย Google',
      '4. การเก็บรักษาและความปลอดภัย',
      '5. การเปิดเผยข้อมูลต่อบุคคลที่สาม',
      '6. Cookie และข้อมูลในเบราว์เซอร์',
      '7. สิทธิของคุณตาม พ.ร.บ.คุ้มครองข้อมูลส่วนบุคคล (PDPA)',
      '8. ติดต่อเรา',
      'การเปลี่ยนแปลงนโยบาย'
    ]);
    expect(el.querySelector('h1')?.textContent?.trim()).toBe('นโยบายความเป็นส่วนตัว');
    expect(text()).toContain(`ปรับปรุงล่าสุด: ${PRIVACY_LAST_UPDATED}`);
  });

  it('จุดที่ผู้ดูแลต้องกรอกเองเป็น [ช่องว่าง] ที่เห็นชัด', () => {
    const todos = Array.from(el.querySelectorAll('.todo')).map(t => t.textContent!.trim());
    expect(todos).toContain('[อีเมลติดต่อ]');
    expect(todos).toContain('[ชื่อผู้ดูแล / ทีมผู้พัฒนา]');
    expect(todos.every(t => t.startsWith('[') && t.endsWith(']'))).toBeTrue();
  });

  it('ตรงกับที่ระบบทำจริง: ชื่อ cookie/localStorage, ไม่เก็บรูปจาก Google, AI รันเอง', () => {
    const codes = Array.from(el.querySelectorAll('.pp-table code')).map(c => c.textContent);
    expect(codes).toEqual(['refresh_token', 'compareList', 'aiGuestQuotaUsed']);
    expect(text()).toContain('เราไม่เก็บรูปโปรไฟล์จาก Google');
    expect(text()).toContain('openid, email, profile');
    expect(text()).toContain('Ollama');
  });

  it('สารบัญเลื่อนไปหัวข้อในหน้าเดียวกัน (ไม่เปลี่ยนหน้า) และย้ายโฟกัสไปหัวข้อ', () => {
    const target = el.querySelector('#pp-cookie') as HTMLElement;
    const scroll = spyOn(target, 'scrollIntoView');
    const link = Array.from(el.querySelectorAll<HTMLAnchorElement>('.pp-toc a')).find(a => a.getAttribute('href') === '#pp-cookie')!;
    const click = new MouseEvent('click', { cancelable: true, bubbles: true });

    link.dispatchEvent(click);

    expect(click.defaultPrevented).toBeTrue();
    expect(scroll).toHaveBeenCalled();
    expect(document.activeElement).toBe(target.querySelector('h2'));
  });

  it('เปิดหน้าแล้วเริ่มที่บนสุด (มาจากลิงก์ใน footer ท้ายหน้า)', () => {
    const scrollTo = spyOn(window, 'scrollTo');
    TestBed.createComponent(PrivacyPolicyComponent).detectChanges();
    expect(scrollTo.calls.mostRecent().args as unknown[]).toEqual([{ top: 0, behavior: 'auto' }]);
  });

  it('ลิงก์จัดการข้อมูลด้วยตัวเองไปหน้าโปรไฟล์ ประวัติ และรายการโปรด', () => {
    const hrefs = Array.from(el.querySelectorAll<HTMLAnchorElement>('#pp-rights a')).map(a => a.getAttribute('href'));
    expect(hrefs).toEqual(['/profile', '/history', '/favorites']);
  });
});
