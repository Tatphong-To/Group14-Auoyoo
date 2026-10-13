import { Injectable } from '@angular/core';
import { BehaviorSubject, Observable } from 'rxjs';

export type AuthView = 'login' | 'register' | 'forgot' | 'reset' | null;

export interface AuthModalOptions {
  /** ข้อความอธิบายเหตุผลที่ต้อง login เช่น "เข้าสู่ระบบเพื่อบันทึกรายการโปรด" (ใช้ตอน view = 'login') */
  reason?: string;
  /** token จาก reset-password link ในอีเมล ใช้เมื่อ view = 'reset' เท่านั้น */
  resetToken?: string | null;
}

/**
 * ศูนย์กลาง state ของ Login/Register/Forgot-password/Reset-password modal ทั้งหมด
 * มี modal แสดงอยู่ "อันเดียวเสมอ" — auth-modal-host เป็นตัวเดียวที่ mount overlay/กรอบ modal จริง
 * ตาม view$ ที่ service นี้ถืออยู่ ส่วน component อื่น (product-card, favorites, login, register ฯลฯ)
 * แค่เรียก open()/switchTo()/close() โดยไม่ต้องรู้จัก DOM ของ modal เลย
 */
@Injectable({ providedIn: 'root' })
export class AuthModalService {
  private readonly viewSubject = new BehaviorSubject<AuthView>(null);
  readonly view$: Observable<AuthView> = this.viewSubject.asObservable();

  private readonly reasonSubject = new BehaviorSubject<string | undefined>(undefined);
  readonly reason$: Observable<string | undefined> = this.reasonSubject.asObservable();

  private readonly resetTokenSubject = new BehaviorSubject<string | null>(null);
  readonly resetToken$: Observable<string | null> = this.resetTokenSubject.asObservable();

  /** username ที่จะเติมให้ฟอร์ม login ตอนสลับมาจาก register ("Back to Login") — อ่านได้ครั้งเดียว */
  private loginPrefill: string | null = null;

  get currentView(): AuthView {
    return this.viewSubject.value;
  }

  /** เปิด modal ใหม่ (ใช้ตอนปิดสนิทอยู่ก่อน เช่น กดปุ่ม "เข้าสู่ระบบ" ที่ navbar) */
  open(view: Exclude<AuthView, null>, options?: AuthModalOptions): void {
    this.reasonSubject.next(options?.reason);
    this.resetTokenSubject.next(options?.resetToken ?? null);
    this.viewSubject.next(view);
  }

  /** สลับเนื้อหาใน modal เดิมที่เปิดอยู่แล้ว โดยไม่ปิด-เปิด overlay ใหม่ (เช่น Login -> Forgot Password) */
  switchTo(view: Exclude<AuthView, null>, options?: { username?: string }): void {
    this.loginPrefill = view === 'login' ? options?.username?.trim() || null : null;
    this.viewSubject.next(view);
  }

  /** LoginComponent เรียกตอนสร้าง — คืน username ที่ฝากไว้ (ถ้ามี) แล้วล้างทิ้ง */
  consumeLoginPrefill(): string | null {
    const value = this.loginPrefill;
    this.loginPrefill = null;
    return value;
  }

  close(): void {
    this.loginPrefill = null;
    this.viewSubject.next(null);
    this.reasonSubject.next(undefined);
    this.resetTokenSubject.next(null);
  }
}
