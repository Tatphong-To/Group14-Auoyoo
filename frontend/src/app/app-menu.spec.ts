import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { AppComponent } from './app.component';

@Component({ standalone: true, template: '<p>page</p>' })
class PageStubComponent {}

/** เมนู ☰ (จอเล็กกว่า 1024px): เปิด/ปิดด้วย X, คลิกนอกแผง, Esc และปิดเองเมื่อเลือกเมนู */
describe('AppComponent: เมนู ☰ แผงด้านข้าง', () => {
  let fixture: ComponentFixture<AppComponent>;
  let el: HTMLElement;
  let router: Router;

  const menuButton = () => el.querySelector('.menu-btn') as HTMLButtonElement;
  const drawer = () => el.querySelector('#site-drawer') as HTMLElement;
  const isOpen = () => drawer().classList.contains('open');
  const flush = () => new Promise(r => setTimeout(r));

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AppComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(),
        provideRouter([{ path: '', component: PageStubComponent }, { path: 'category', component: PageStubComponent },
          { path: 'recommendations', component: PageStubComponent }])]
    }).compileComponents();
    fixture = TestBed.createComponent(AppComponent);
    el = fixture.nativeElement;
    router = TestBed.inject(Router);
    await router.navigateByUrl('/');
    fixture.detectChanges();
  });

  afterEach(() => document.body.classList.remove('drawer-open'));

  function open(): void {
    menuButton().click();
    fixture.detectChanges();
  }

  it('ปิดอยู่ตอนแรก: ซ่อนจาก screen reader และกดไม่ได้ (inert); ปุ่ม ☰ บอกสถานะ', () => {
    expect(isOpen()).toBeFalse();
    expect(drawer().getAttribute('aria-hidden')).toBe('true');
    expect(drawer().hasAttribute('inert')).toBeTrue();
    expect(menuButton().getAttribute('aria-expanded')).toBe('false');
    expect(menuButton().getAttribute('aria-controls')).toBe('site-drawer');
  });

  it('กด ☰ -> แผงเปิด มี หน้าหลัก / หมวดหมู่ / แนะนำ, โฟกัสไปปุ่ม X, หน้าข้างหลังไม่เลื่อน', async () => {
    open();
    await flush();
    expect(isOpen()).toBeTrue();
    expect(menuButton().getAttribute('aria-expanded')).toBe('true');
    expect(drawer().hasAttribute('inert')).toBeFalse();
    expect(Array.from(drawer().querySelectorAll('.drawer-nav a')).map(a => a.textContent!.replace(/home|category|auto_awesome/, '').trim()))
      .toEqual(['หน้าหลัก', 'หมวดหมู่', 'แนะนำ']);
    expect(document.activeElement).toBe(el.querySelector('.drawer-close'));
    expect(document.body.classList).toContain('drawer-open');
  });

  it('ปิดด้วยปุ่ม X -> โฟกัสกลับปุ่ม ☰', async () => {
    open();
    (el.querySelector('.drawer-close') as HTMLButtonElement).click();
    fixture.detectChanges();
    await flush();
    expect(isOpen()).toBeFalse();
    expect(document.activeElement).toBe(menuButton());
    expect(document.body.classList).not.toContain('drawer-open');
  });

  it('คลิกนอกแผง (ฉากหลัง) -> ปิด', () => {
    open();
    (el.querySelector('.drawer-backdrop') as HTMLElement).click();
    fixture.detectChanges();
    expect(isOpen()).toBeFalse();
    expect(el.querySelector('.drawer-backdrop')).toBeNull();
  });

  it('กด Esc -> ปิด', () => {
    open();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    fixture.detectChanges();
    expect(isOpen()).toBeFalse();
  });

  it('เลือกเมนู -> ไปหน้านั้นและแผงปิดเอง', async () => {
    open();
    (Array.from(drawer().querySelectorAll('.drawer-nav a'))[1] as HTMLAnchorElement).click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(router.url).toBe('/category');
    expect(isOpen()).toBeFalse();
  });

  it('เปลี่ยนหน้าด้วยวิธีอื่น (เช่น ปุ่มย้อนกลับ) ระหว่างแผงเปิด -> ปิด', async () => {
    open();
    await router.navigateByUrl('/recommendations');
    fixture.detectChanges();
    expect(isOpen()).toBeFalse();
  });

  it('โลโก้เป็นลิงก์กลับหน้าหลัก (routerLink, มี aria-label/alt)', async () => {
    const logo = el.querySelector('.header a.logo') as HTMLAnchorElement;
    expect(logo.getAttribute('href')).toBe('/');
    expect(logo.getAttribute('aria-label')).toBe('กลับหน้าหลัก Auoyoo');
    expect(logo.querySelector('img')!.getAttribute('alt')).toBeTruthy();
    await router.navigateByUrl('/category');
    logo.click();
    await fixture.whenStable();
    expect(router.url).toBe('/');
  });

  it('กดโลโก้ขณะอยู่หน้าหลัก -> เลื่อนขึ้นบนสุดแบบ smooth', () => {
    const scrollTo = spyOn(window, 'scrollTo');
    (el.querySelector('.header a.logo') as HTMLAnchorElement).click();
    expect(scrollTo.calls.mostRecent().args as unknown[]).toEqual([{ top: 0, behavior: 'smooth' }]);
  });
});
