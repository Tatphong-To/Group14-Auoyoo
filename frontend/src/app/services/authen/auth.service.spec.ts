import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';

import { AuthService } from './auth.service';
import { environment } from '../../../environments/environment';

describe('AuthService', () => {
  let service: AuthService;
  let httpMock: HttpTestingController;

  const mockResponse = { token: 'jwt-token-abc', username: 'tester', fullName: 'Tester' };

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();

    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()]
    });
    service = TestBed.inject(AuthService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    httpMock.verify();
    localStorage.clear();
    sessionStorage.clear();
  });

  it('should be created', () => {
    expect(service).toBeTruthy();
  });

  it('login(rememberMe=true) เก็บ token/username ใน localStorage และไม่เหลือใน sessionStorage', () => {
    service.login('user1', 'pass1234', true).subscribe();
    httpMock.expectOne(`${environment.apiUrl}/auth/login`).flush(mockResponse);

    expect(localStorage.getItem('token')).toBe('jwt-token-abc');
    expect(localStorage.getItem('username')).toBe('tester');
    expect(sessionStorage.getItem('token')).toBeNull();
    expect(sessionStorage.getItem('username')).toBeNull();
  });

  it('login(rememberMe=false) เก็บ token/username ใน sessionStorage และไม่เหลือใน localStorage', () => {
    service.login('user1', 'pass1234', false).subscribe();
    httpMock.expectOne(`${environment.apiUrl}/auth/login`).flush(mockResponse);

    expect(sessionStorage.getItem('token')).toBe('jwt-token-abc');
    expect(sessionStorage.getItem('username')).toBe('tester');
    expect(localStorage.getItem('token')).toBeNull();
    expect(localStorage.getItem('username')).toBeNull();
  });

  it('login() ไม่ระบุ rememberMe -> default เป็น false (sessionStorage)', () => {
    service.login('user1', 'pass1234').subscribe();
    httpMock.expectOne(`${environment.apiUrl}/auth/login`).flush(mockResponse);

    expect(sessionStorage.getItem('token')).toBe('jwt-token-abc');
    expect(localStorage.getItem('token')).toBeNull();
  });

  it('login ซ้ำด้วย rememberMe ตรงข้ามกับครั้งก่อน ต้องล้าง token เก่าที่ storage เดิมทิ้ง (กันซ้ำ)', () => {
    service.login('user1', 'pass1234', true).subscribe();
    httpMock.expectOne(`${environment.apiUrl}/auth/login`).flush(mockResponse);
    expect(localStorage.getItem('token')).toBe('jwt-token-abc');

    service.login('user1', 'pass1234', false).subscribe();
    httpMock.expectOne(`${environment.apiUrl}/auth/login`).flush(mockResponse);

    expect(sessionStorage.getItem('token')).toBe('jwt-token-abc');
    expect(localStorage.getItem('token')).toBeNull(); // token เก่าใน localStorage ต้องถูกลบไปแล้ว
  });

  it('getToken()/getUsername() หาเจอไม่ว่า token จะอยู่ localStorage หรือ sessionStorage', () => {
    sessionStorage.setItem('token', 'session-token');
    sessionStorage.setItem('username', 'session-user');
    expect(service.getToken()).toBe('session-token');
    expect(service.getUsername()).toBe('session-user');
    expect(service.isLoggedIn()).toBeTrue();

    sessionStorage.clear();
    localStorage.setItem('token', 'local-token');
    localStorage.setItem('username', 'local-user');
    expect(service.getToken()).toBe('local-token');
    expect(service.getUsername()).toBe('local-user');
    expect(service.isLoggedIn()).toBeTrue();
  });

  it('isLoggedIn() คืน false เมื่อไม่มี token ทั้งสอง storage', () => {
    expect(service.isLoggedIn()).toBeFalse();
  });

  it('logout() ล้าง token/username ออกจากทั้ง localStorage และ sessionStorage พร้อมกัน', () => {
    localStorage.setItem('token', 'a');
    localStorage.setItem('username', 'a');
    sessionStorage.setItem('token', 'b');
    sessionStorage.setItem('username', 'b');

    service.logout();

    expect(localStorage.getItem('token')).toBeNull();
    expect(localStorage.getItem('username')).toBeNull();
    expect(sessionStorage.getItem('token')).toBeNull();
    expect(sessionStorage.getItem('username')).toBeNull();
    expect(service.isLoggedIn()).toBeFalse();
  });

  it('register() auto-login แบบ session เท่านั้น (ไม่มี checkbox Remember Me ในฟอร์ม Register)', () => {
    service.register('user1', 'user1@example.com', 'Passw0rd!', 'user1').subscribe();
    httpMock.expectOne(`${environment.apiUrl}/auth/register`).flush(mockResponse);

    expect(sessionStorage.getItem('token')).toBe('jwt-token-abc');
    expect(localStorage.getItem('token')).toBeNull();
  });
});
