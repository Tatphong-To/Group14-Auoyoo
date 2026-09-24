import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, distinctUntilChanged, tap } from 'rxjs';
import { environment } from '../../../environments/environment';

interface AuthResponse {
  token: string;
  username: string;
  fullName: string;
}

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly apiUrl = `${environment.apiUrl}/auth`;

  // แหล่งความจริงยังเป็น token ใน local/sessionStorage (isLoggedIn()) — subject นี้แค่แจ้งเตือนเมื่อค่านั้นเปลี่ยน
  private readonly loggedInSubject = new BehaviorSubject<boolean>(this.isLoggedIn());
  readonly loggedIn$: Observable<boolean> = this.loggedInSubject.asObservable().pipe(distinctUntilChanged());

  constructor(private http: HttpClient) {
    // sync ข้ามแท็บ: login/logout แบบ Remember Me (localStorage) จากแท็บอื่น
    // (sessionStorage ไม่ยิง storage event ข้ามแท็บ แต่ก็ไม่ได้แชร์ข้ามแท็บอยู่แล้ว)
    if (typeof window !== 'undefined') {
      window.addEventListener('storage', event => {
        if (event.key === 'token' || event.key === null) {
          this.emitLoginState();
        }
      });
    }
  }

  // rememberMe ใช้แค่ฝั่ง browser เลือกที่เก็บ token เท่านั้น ไม่ส่งไป backend (backend ไม่รู้จัก field นี้)
  login(username: string, password: string, rememberMe: boolean = false): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.apiUrl}/login`, { username, password })
      .pipe(
        tap(res => this.saveSession(res, rememberMe))
      );
  }

  register(username: string, email: string, password: string, fullName: string): Observable<AuthResponse> {
    return this.http.post<AuthResponse>(`${this.apiUrl}/register`, { username, email, password, fullName })
      .pipe(
        // ฟอร์ม Register ไม่มี checkbox Remember Me -> auto-login แบบ session เท่านั้น (ไม่ persist ข้าม browser)
        tap(res => this.saveSession(res, false))
      );
  }

  logout(): void {
    // ลบทั้ง 2 storage พร้อมกันเสมอ กันเคส token ค้างจากการ login แบบ remember/ไม่ remember สลับกันมาก่อนหน้า
    localStorage.removeItem('token');
    localStorage.removeItem('username');
    sessionStorage.removeItem('token');
    sessionStorage.removeItem('username');
    this.emitLoginState();
  }

  getToken(): string | null {
    return localStorage.getItem('token') || sessionStorage.getItem('token');
  }

  isLoggedIn(): boolean {
    return !!this.getToken();
  }

  getUsername(): string | null {
    return localStorage.getItem('username') || sessionStorage.getItem('username');
  }

  private saveSession(res: AuthResponse, rememberMe: boolean): void {
    const store = rememberMe ? localStorage : sessionStorage;
    const other = rememberMe ? sessionStorage : localStorage;

    store.setItem('token', res.token);
    store.setItem('username', res.username);

    // กันซ้ำ: ถ้าเคย login ไว้ในอีกที่หนึ่งด้วยโหมดตรงข้าม ให้ลบทิ้งไป ไม่ให้ token เก่าค้าง
    other.removeItem('token');
    other.removeItem('username');
    this.emitLoginState();
  }

  private emitLoginState(): void {
    this.loggedInSubject.next(this.isLoggedIn());
  }
}
