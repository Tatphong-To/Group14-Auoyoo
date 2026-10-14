import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';

import { CompareBarComponent } from './compare-bar.component';
import { CompareService } from '../../services/compare/compare.service';
import { Product } from '../../models/product';

// ลิงก์ร้านปลอม — ห้ามใช้ลิงก์ร้านค้าจริงในเทสต์
const product = (id: number, name = `Notebook ชื่อยาวมากสำหรับทดสอบการตัดสองบรรทัด ${id}`): Product => ({
  id, category: 'Notebook', productName: name, url: 'https://shop.example.invalid/p', priceMin: 31990
});

describe('CompareBarComponent', () => {
  let fixture: ComponentFixture<CompareBarComponent>;
  let compare: CompareService;
  let el: HTMLElement;

  beforeEach(async () => {
    localStorage.clear();
    sessionStorage.clear();
    await TestBed.configureTestingModule({
      imports: [CompareBarComponent],
      providers: [provideRouter([])]
    }).compileComponents();
    compare = TestBed.inject(CompareService);
    compare.clear();
    fixture = TestBed.createComponent(CompareBarComponent);
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  afterEach(() => compare.clear());

  it('ไม่มีสินค้า -> ไม่แสดงแถบและไม่มีที่ว่างท้ายหน้า', () => {
    expect(el.querySelector('.compare-bar')).toBeNull();
    expect(el.querySelector('.cb-spacer')).toBeNull();
  });

  it('การ์ดในแถบ: รูป 64px ชื่อเต็ม (ตัด 2 บรรทัดด้วย CSS) ราคา และปุ่ม X อยู่ในการ์ดพร้อม aria-label', () => {
    compare.toggle(product(1));
    fixture.detectChanges();
    const card = el.querySelector('.cb-card')!;
    expect(card.querySelector('img')?.getAttribute('width')).toBe('64');
    expect(card.querySelector('.cb-name')?.textContent).toContain('ชื่อยาวมาก');
    expect(card.querySelector('.cb-price')?.textContent?.trim()).toBe('฿31,990');
    const remove = card.querySelector('.cb-remove') as HTMLButtonElement;
    expect(remove.getAttribute('aria-label')).toBe(`เอา ${product(1).productName} ออกจากการเปรียบเทียบ`);
    // X ต้องไม่ล้นออกนอกการ์ด (ไม่งั้นถูก overflow ของแถบตัดขอบ)
    const c = card.getBoundingClientRect();
    const x = remove.getBoundingClientRect();
    expect(x.top).toBeGreaterThanOrEqual(c.top);
    expect(x.right).toBeLessThanOrEqual(c.right);
    expect(x.width).toBeGreaterThanOrEqual(32);
    expect(x.height).toBeGreaterThanOrEqual(32);
  });

  it('กด X -> เอาชิ้นนั้นออก; ล้างทั้งหมด -> แถบหาย', () => {
    compare.toggle(product(1));
    compare.toggle(product(2));
    fixture.detectChanges();
    (el.querySelectorAll('.cb-remove')[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(compare.items.map(p => p.id)).toEqual([2]);
    (el.querySelector('.cb-clear') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.compare-bar')).toBeNull();
  });

  it('ปุ่มเปรียบเทียบกดได้เมื่อมีอย่างน้อย 2 ชิ้น แล้วไปหน้าเปรียบเทียบ', () => {
    const router = TestBed.inject(Router);
    const navigate = spyOn(router, 'navigate').and.resolveTo(true);
    compare.toggle(product(1));
    fixture.detectChanges();
    const go = el.querySelector('.cb-compare') as HTMLButtonElement;
    expect(go.disabled).toBeTrue();
    compare.toggle(product(2));
    fixture.detectChanges();
    expect(go.disabled).toBeFalse();
    go.click();
    expect(navigate).toHaveBeenCalledWith(['/recommendations'], { queryParams: { ids: '1,2' } });
  });

  it('มีที่ว่างท้ายหน้าเท่าความสูงแถบ เนื้อหาท้ายหน้าจึงเลื่อนพ้นแถบได้', async () => {
    compare.toggle(product(1));
    fixture.detectChanges();
    await new Promise(r => setTimeout(r, 50)); // รอ ResizeObserver
    fixture.detectChanges();
    const bar = el.querySelector('.compare-bar')!.getBoundingClientRect().height;
    const spacer = (el.querySelector('.cb-spacer') as HTMLElement).getBoundingClientRect().height;
    expect(bar).toBeGreaterThan(0);
    expect(Math.abs(spacer - bar)).toBeLessThanOrEqual(1);
  });

  it('ย่อแถบ -> ซ่อนการ์ดและปุ่ม เหลือหัวแถบ', () => {
    compare.toggle(product(1));
    fixture.detectChanges();
    (el.querySelector('.cb-toggle') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(el.querySelector('.cb-items')).toBeNull();
    expect(el.querySelector('.cb-toggle')?.getAttribute('aria-expanded')).toBe('false');
  });
});
