import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { BehaviorSubject, of } from 'rxjs';

import { AiChatPanelComponent } from './ai-chat-panel.component';
import { RecommendationsComponent, ChatMessage } from './recommendations.component';
import { CurrentUser, UserProfileService } from '../../services/user-profile/user-profile.service';
import { RecommendService } from '../../services/recommend/recommend.service';
import { AuthService } from '../../services/authen/auth.service';

const GREETING: ChatMessage = { role: 'bot', text: 'สวัสดีครับ' };

describe('AiChatPanelComponent', () => {
  let fixture: ComponentFixture<AiChatPanelComponent>;
  let panel: AiChatPanelComponent;
  let el: HTMLElement;

  function render(inputs: Partial<Record<keyof AiChatPanelComponent, unknown>>): void {
    for (const [k, v] of Object.entries(inputs)) fixture.componentRef.setInput(k, v);
    fixture.detectChanges();
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AiChatPanelComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()]
    }).compileComponents();
    fixture = TestBed.createComponent(AiChatPanelComponent);
    panel = fixture.componentInstance;
    el = fixture.nativeElement;
  });

  it('ยังไม่เริ่มแชท: โลโก้ หัวข้อ คำอธิบาย ปุ่มแนะนำอัตโนมัติ และไม่มีฟองทักทายซ้ำ', () => {
    render({ messages: [GREETING], isLoggedIn: true });
    expect(el.querySelector('.logo-frame img')?.getAttribute('src')).toBe('images/logo.png');
    expect(el.querySelector('.welcome-title')?.textContent).toBe('คุณกำลังหาอุปกรณ์ที่ใช่อยู่หรอ??');
    expect(el.querySelector('.auto-btn')).not.toBeNull();
    expect(el.querySelector('.bubble')).toBeNull();
  });

  it('กำลังแชท: ฟองทักทาย + ข้อความผู้ใช้ใช้รูปโปรไฟล์ของผู้ใช้; รายการข้อความเป็น aria-live', () => {
    render({ messages: [GREETING, { role: 'user', text: 'โน้ตบุ๊ก' }], userAvatar: 'https://cdn.example.invalid/me.png', isLoggedIn: true });
    expect(el.querySelector('.welcome')).toBeNull();
    expect(el.querySelector('.messages')?.getAttribute('aria-live')).toBe('polite');
    expect(el.querySelector('.msg.user img')?.getAttribute('src')).toBe('https://cdn.example.invalid/me.png');
    expect(el.querySelector('.msg:not(.user) .avatar.bot')).not.toBeNull();
    render({ userAvatar: 'https://cdn.example.invalid/new.png' });
    expect(el.querySelector('.msg.user img')?.getAttribute('src')).toBe('https://cdn.example.invalid/new.png');
  });

  it('ระหว่าง AI ตอบ: จุด 3 จุด และส่งไม่ได้', () => {
    render({ messages: [GREETING, { role: 'user', text: 'x' }], loading: true, input: 'ข้อความ', isLoggedIn: true });
    expect(el.querySelectorAll('.typing .dot').length).toBe(3);
    expect((el.querySelector('.send') as HTMLButtonElement).disabled).toBeTrue();
  });

  it('Enter = ส่ง, Shift+Enter = ขึ้นบรรทัดใหม่, ช่องว่างส่งไม่ได้; ปุ่มส่งมี aria-label', () => {
    let sent = 0;
    panel.send.subscribe(() => sent++);
    render({ messages: [GREETING], isLoggedIn: true, input: '   ' });
    const textarea = el.querySelector('textarea')!;
    const send = el.querySelector('.send') as HTMLButtonElement;
    expect(send.getAttribute('aria-label')).toBe('ส่งข้อความ');
    expect(send.disabled).toBeTrue();
    textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(sent).toBe(0);

    render({ input: 'โน้ตบุ๊ก' });
    textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', shiftKey: true }));
    expect(sent).toBe(0);
    const enter = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true });
    textarea.dispatchEvent(enter);
    expect(sent).toBe(1);
    expect(enter.defaultPrevented).toBeTrue();
  });

  it('guest เห็นโควตาที่เหลือ (เหลือ 1 = สีแดงเลือดหมู) และกด "เข้าสู่ระบบ" ได้', () => {
    let login = 0;
    panel.login.subscribe(() => login++);
    render({ messages: [GREETING], isLoggedIn: false, guestRemaining: 3, guestQuotaMax: 5 });
    expect(el.querySelector('.quota')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('เหลือ 3 จาก 5 ครั้ง · เข้าสู่ระบบเพื่อใช้งานไม่จำกัด');
    expect(el.querySelector('.quota strong')?.classList).not.toContain('low');
    render({ guestRemaining: 1 });
    expect(el.querySelector('.quota strong')?.classList).toContain('low');
    (el.querySelector('.quota .link') as HTMLButtonElement).click();
    expect(login).toBe(1);
  });

  it('ล็อกอินแล้วไม่เห็นข้อความโควตา', () => {
    render({ messages: [GREETING], isLoggedIn: true, guestRemaining: 0 });
    expect(el.querySelector('.quota')).toBeNull();
    expect((el.querySelector('textarea') as HTMLTextAreaElement).disabled).toBeFalse();
  });

  it('guest หมดโควตา: ช่องพิมพ์ ปุ่มส่ง และปุ่มแนะนำอัตโนมัติกดไม่ได้ พร้อมข้อความให้เข้าสู่ระบบ', () => {
    render({ messages: [GREETING], isLoggedIn: false, guestRemaining: 0, guestQuotaMax: 5, input: 'แท็บเล็ต' });
    expect((el.querySelector('textarea') as HTMLTextAreaElement).disabled).toBeTrue();
    expect((el.querySelector('.send') as HTMLButtonElement).disabled).toBeTrue();
    expect((el.querySelector('.auto-btn') as HTMLButtonElement).disabled).toBeTrue();
    expect(el.querySelector('.quota.out')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('ใช้ครบ 5 ครั้งแล้ว เข้าสู่ระบบเพื่อใช้งานต่อ');
  });
});

describe('RecommendationsComponent: รูปผู้ใช้ในแชท', () => {
  let user$: BehaviorSubject<CurrentUser | null>;

  beforeEach(async () => {
    user$ = new BehaviorSubject<CurrentUser | null>(null);
    const loggedIn$ = new BehaviorSubject(true);
    await TestBed.configureTestingModule({
      imports: [RecommendationsComponent],
      providers: [
        provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: UserProfileService, useValue: { currentUser$: user$.asObservable() } },
        { provide: AuthService, useValue: { isLoggedIn: () => true, loggedIn$: loggedIn$.asObservable() } },
        { provide: RecommendService, useValue: jasmine.createSpyObj('RecommendService', { query: of(), getAuto: of() }) }
      ]
    }).compileComponents();
  });

  it('ใช้รูปเดียวกับ navbar และเปลี่ยนตามทันที; ไม่มีรูป = รูปเริ่มต้น', () => {
    const fixture = TestBed.createComponent(RecommendationsComponent);
    fixture.detectChanges();
    const component = fixture.componentInstance;
    expect(component.userAvatar).toBe('/images/default-avatar.svg');
    user$.next({ username: 'a', email: 'a@example.com', avatarUrl: 'https://cdn.example.invalid/a.png' });
    expect(component.userAvatar).toBe('https://cdn.example.invalid/a.png');
    user$.next({ username: 'a', email: 'a@example.com', avatarUrl: 'https://cdn.example.invalid/b.png' });
    expect(component.userAvatar).toBe('https://cdn.example.invalid/b.png');
    user$.next(null);
    expect(component.userAvatar).toBe('/images/default-avatar.svg');
  });
});
