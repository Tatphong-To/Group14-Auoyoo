import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { RecommendationsComponent } from './recommendations.component';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';

describe('RecommendationsComponent', () => {
  let component: RecommendationsComponent;
  let fixture: ComponentFixture<RecommendationsComponent>;

  beforeEach(async () => {
    localStorage.removeItem('aiGuestQuotaUsed');
    localStorage.removeItem('token');
    sessionStorage.removeItem('token');

    await TestBed.configureTestingModule({
      imports: [RecommendationsComponent],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()]
    })
    .compileComponents();

    fixture = TestBed.createComponent(RecommendationsComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
  });

  afterEach(() => localStorage.removeItem('aiGuestQuotaUsed'));

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('opens the login modal when a guest has used up the free quota', () => {
    const authModal = TestBed.inject(AuthModalService);
    spyOn(authModal, 'open');
    component.guestRemaining = 0;
    component.chatInput = 'โน้ตบุ๊ค งบ 20000';

    component.sendQuery();

    expect(authModal.open).toHaveBeenCalledWith('login', jasmine.objectContaining({ reason: jasmine.any(String) }));
    expect(component.chatLoading).toBeFalse();
  });

  it('shows the backend 429 message in the chat and stops loading', () => {
    const httpMock = TestBed.inject(HttpTestingController);
    component.chatInput = 'โน้ตบุ๊ค งบ 20000';

    component.sendQuery();
    expect(component.chatLoading).toBeTrue();
    httpMock.expectOne(req => req.url.endsWith('/recommend/query')).flush(
      { message: 'ใช้งาน AI แนะนำสินค้าบ่อยเกินไป กรุณาลองใหม่ในอีกประมาณ 30 นาที' },
      { status: 429, statusText: 'Too Many Requests' });

    expect(component.chatLoading).toBeFalse();
    expect(component.chatMessages[component.chatMessages.length - 1].text)
      .toBe('ใช้งาน AI แนะนำสินค้าบ่อยเกินไป กรุณาลองใหม่ในอีกประมาณ 30 นาที');
    expect(component.guestRemaining).toBe(component.guestQuotaMax); // error ไม่นับโควตา guest
  });

  it('shows the backend notice before the AI narration', () => {
    const httpMock = TestBed.inject(HttpTestingController);
    component.chatInput = 'โน้ตบุ๊ค Apple';

    component.sendQuery();
    httpMock.expectOne(req => req.url.endsWith('/recommend/query')).flush({
      understood: true, reason: 'หมวด Notebook', products: [],
      message: 'ไม่พบแบรนด์ Apple ในระบบ จึงแสดงสินค้าแบรนด์อื่นให้แทน',
      narration: 'คำอธิบายจาก AI'
    });

    expect(component.chatMessages[component.chatMessages.length - 1].text)
      .toBe('ไม่พบแบรนด์ Apple ในระบบ จึงแสดงสินค้าแบรนด์อื่นให้แทน\n\nคำอธิบายจาก AI');
  });

  it('shows a polite message on 503 without a body and stops loading', () => {
    const httpMock = TestBed.inject(HttpTestingController);

    component.autoRecommend();
    httpMock.expectOne(req => req.url.endsWith('/recommend/auto')).flush(
      null, { status: 503, statusText: 'Service Unavailable' });

    expect(component.chatLoading).toBeFalse();
    expect(component.chatMessages[component.chatMessages.length - 1].text)
      .toBe('บริการ AI ไม่พร้อมใช้งานในขณะนี้ กรุณาลองใหม่อีกครั้ง');
  });
});
