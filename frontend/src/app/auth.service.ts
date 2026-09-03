import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { BehaviorSubject, Observable, catchError, tap, throwError } from 'rxjs';
import { LoginRequest, LoginResponse } from './auth.models';

const TOKEN_KEY = 'auoyoo_token';
const USERNAME_KEY = 'auoyoo_username';

@Injectable({ providedIn: 'root' })
export class AuthService {
  // ตั้งค่า URL ของ Spring Boot backend ตรงนี้ (หรือย้ายไปไว้ใน environment.ts)
  private readonly apiBaseUrl = 'http://localhost:8080';

  // header/navbar subscribe ตัวนี้เพื่อโชว์ชื่อ user แบบ realtime
  private currentUsernameSubject = new BehaviorSubject<string | null>(this.readStoredUsername());
  currentUsername$: Observable<string | null> = this.currentUsernameSubject.asObservable();

  constructor(private http: HttpClient) {}

  private readStoredUsername(): string | null {
    return localStorage.getItem(USERNAME_KEY) || sessionStorage.getItem(USERNAME_KEY);
  }

  get isLoggedIn(): boolean {
    return !!this.currentUsernameSubject.value;
  }

  login(credentials: LoginRequest, remember: boolean): Observable<LoginResponse> {
    return this.http
      .post<LoginResponse>(`${this.apiBaseUrl}/api/auth/login`, credentials)
      .pipe(
        tap((res) => this.setSession(res, remember)),
        catchError((err: HttpErrorResponse) => {
          const message = err.error?.message || 'Username หรือ Password ไม่ถูกต้อง';
          return throwError(() => new Error(message));
        })
      );
  }

  private setSession(res: LoginResponse, remember: boolean): void {
    const storage = remember ? localStorage : sessionStorage;
    storage.setItem(TOKEN_KEY, res.token);
    storage.setItem(USERNAME_KEY, res.username);
    this.currentUsernameSubject.next(res.username);
  }

  logout(): void {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USERNAME_KEY);
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(USERNAME_KEY);
    this.currentUsernameSubject.next(null);
  }

  getToken(): string | null {
    return localStorage.getItem(TOKEN_KEY) || sessionStorage.getItem(TOKEN_KEY);
  }
}