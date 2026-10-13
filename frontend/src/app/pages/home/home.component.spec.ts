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
      '/category/notebook', '/category/headphone', '/category/printer', '/category/accessories', '/category/keyboard'
    ]);
  });

  it('การ์ด Gadget ใช้ slug ใหม่ ยกเว้น Power Bank / Tablets ที่ยังคงไว้ตามเดิม', () => {
    expect(hrefs('a.gadget-card')).toEqual([
      '/category/notebook', '/category/printer', '/category/แบตสำรอง', '/category/headphone', '/category/แท็บเล็ต'
    ]);
  });
});
