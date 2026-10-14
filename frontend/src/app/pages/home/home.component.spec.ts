import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { HomeComponent } from './home.component';

describe('HomeComponent', () => {
  let component: HomeComponent;
  let fixture: ComponentFixture<HomeComponent>;
  let el: HTMLElement;

  const hrefs = (selector: string) =>
    Array.from(el.querySelectorAll<HTMLAnchorElement>(selector)).map(a => decodeURI(a.getAttribute('href') ?? ''));

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [HomeComponent],
      providers: [provideRouter([])]
    })
    .compileComponents();

    fixture = TestBed.createComponent(HomeComponent);
    component = fixture.componentInstance;
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('ปุ่มหมวดหมู่ 5 อันใช้ slug ภาษาอังกฤษเดียวกับหน้าหมวดหมู่', () => {
    expect(hrefs('a.category-card')).toEqual([
      '/category/notebook', '/category/audio', '/category/printer', '/category/accessories', '/category/keyboard-mouse'
    ]);
  });

  it('Gadget: 5 การ์ดเฉพาะหมวดที่มีสินค้า (ไม่มี Power Bank / Tablets) และไปหมวดในเมนูที่รวมหมวดนั้นไว้ (Keyboard / Mouse -> คีย์บอร์ด & เมาส์)', () => {
    expect(hrefs('a.gadget-card')).toEqual([
      '/category/notebook', '/category/printer', '/category/keyboard-mouse', '/category/audio', '/category/keyboard-mouse'
    ]);
    const titles = Array.from(el.querySelectorAll('.gadget-label')).map(e => e.textContent?.trim());
    expect(titles).toEqual(['Laptops', 'Printer', 'Keyboard', 'Headphone', 'Mouse']);
    expect(el.textContent).not.toContain('Power Bank');
    expect(el.textContent).not.toContain('Tablets');
  });

  it('ตำแหน่งชื่อการ์ดตาม mockup: Laptops/Headphone ซ้ายล่าง, Printer/Keyboard/Mouse ขวาบน', () => {
    const pos = (area: string) => el.querySelector(`.gadget-${area} .gadget-label`)!.classList;
    expect(pos('laptop')).toContain('bottom-left');
    expect(pos('headphone')).toContain('bottom-left');
    for (const area of ['printer', 'keyboard', 'mouse']) {
      expect(pos(area)).withContext(area).toContain('top-right');
    }
  });

  it('รูปการ์ดทั้งหมดเป็นไฟล์ในเว็บเราเอง', () => {
    const srcs = Array.from(el.querySelectorAll<HTMLImageElement>('.gadget-card img')).map(i => i.getAttribute('src'));
    expect(srcs).toEqual(['images/lab.jpg', 'images/prin.jpg', 'images/gadget-keyboard.jpg', 'images/head.jpg', 'images/gadget-mouse.jpg']);
  });
});
