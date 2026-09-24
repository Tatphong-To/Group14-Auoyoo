import { Component, OnDestroy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { Subscription, timer } from 'rxjs';
import { PasswordResetService } from '../services/password-reset/password-reset.service';
import { AuthModalService } from '../services/auth-modal/auth-modal.service';

const RESEND_COOLDOWN_SECONDS = 60;

type ForgotPasswordView = 'email' | 'sent';

/**
 * เนื้อหา "ลืมรหัสผ่าน" — View A (กรอกอีเมล, Reactive Forms) + View B (ตรวจสอบอีเมล)
 * เรียก POST /api/auth/forgot-password จริงผ่าน PasswordResetService
 * Content-only: ไม่มี overlay/กรอบ/ปุ่มปิดของตัวเอง — render อยู่ใน auth-modal-host เสมอ
 * (host เป็นเจ้าของ overlay/ปุ่ม X เดียวของทั้งระบบ กัน modal ซ้อนกัน)
 */
@Component({
  selector: 'app-forgot-password-modal',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './forgot-password-modal.component.html',
  styleUrl: './forgot-password-modal.component.css'
})
export class ForgotPasswordModalComponent implements OnDestroy {
  view: ForgotPasswordView = 'email';
  loading = false;
  errorMessage = '';
  submitted = false;

  // อีเมลที่ "ส่งไปแล้วจริง" ใช้แสดงใน View B — แยกจาก form เพื่อกันค่าคลาดเคลื่อนถ้า form ถูกแก้ต่อ
  sentToEmail = '';

  resendCooldown = 0;
  resendMessage = '';
  private cooldownSub?: Subscription;
  private resendMessageSub?: Subscription;

  readonly emailForm: FormGroup;

  constructor(
    private fb: FormBuilder,
    private passwordResetService: PasswordResetService,
    private authModal: AuthModalService
  ) {
    this.emailForm = this.fb.group({
      email: ['', [Validators.required, Validators.email]]
    });
  }

  // ออกจาก view นี้ (สลับไป view อื่นใน host, หรือปิด modal ทั้งก้อน) -> component instance ถูก destroy
  // เสมอ (ngSwitchCase) -> cooldown timer ต้อง unsubscribe ที่นี่ กัน leak (state ที่เหลือทิ้งไปเองเพราะ
  // สร้าง instance ใหม่ทุกครั้งที่กลับเข้า view นี้อยู่แล้ว)
  ngOnDestroy(): void {
    this.cooldownSub?.unsubscribe();
    this.resendMessageSub?.unsubscribe();
  }

  get emailControl() {
    return this.emailForm.get('email')!;
  }

  // แสดงหลัง submit หรือเมื่อผู้ใช้เคยแก้ค่าแล้วและ blur ออกจากช่องเท่านั้น
  get emailErrorMessage(): string | null {
    if (!this.showError()) {
      return null;
    }
    if (this.emailControl.hasError('required')) {
      return 'กรุณากรอกอีเมล';
    }
    if (this.emailControl.hasError('email')) {
      return 'กรุณากรอกอีเมลให้ถูกต้อง';
    }
    return null;
  }

  showError(): boolean {
    return this.emailControl.invalid && (this.submitted || (this.emailControl.dirty && this.emailControl.touched));
  }

  get resendLabel(): string {
    if (this.resendCooldown > 0) {
      const m = Math.floor(this.resendCooldown / 60).toString().padStart(2, '0');
      const s = (this.resendCooldown % 60).toString().padStart(2, '0');
      return `ส่งลิงก์อีกครั้ง (${m}:${s})`;
    }
    return 'ส่งลิงก์อีกครั้ง';
  }

  onSubmit(): void {
    this.submitted = true;
    this.errorMessage = '';

    if (this.emailForm.invalid) {
      return;
    }

    const email = (this.emailControl.value as string).trim();
    this.loading = true;

    this.passwordResetService.forgotPassword(email).subscribe({
      next: () => {
        this.loading = false;
        this.sentToEmail = email;
        this.view = 'sent';
        this.startResendCooldown();
      },
      error: (err: HttpErrorResponse) => {
        this.loading = false;
        this.errorMessage = err.error?.message || 'เกิดข้อผิดพลาด กรุณาลองใหม่อีกครั้ง';
      }
    });
  }

  onResend(): void {
    if (this.resendCooldown > 0 || this.loading) {
      return;
    }
    this.loading = true;
    this.passwordResetService.forgotPassword(this.sentToEmail).subscribe({
      next: () => {
        this.loading = false;
        this.resendMessage = 'ส่งลิงก์ใหม่ไปยังอีเมลแล้ว';
        this.startResendCooldown();

        this.resendMessageSub?.unsubscribe();
        this.resendMessageSub = timer(4000).subscribe(() => (this.resendMessage = ''));
      },
      error: (err: HttpErrorResponse) => {
        this.loading = false;
        this.errorMessage = err.error?.message || 'เกิดข้อผิดพลาด กรุณาลองใหม่อีกครั้ง';
      }
    });
  }

  onCancel(): void {
    this.resetForm();
    this.authModal.switchTo('login');
  }

  onBackToLogin(): void {
    this.resetForm();
    this.authModal.switchTo('login');
  }

  private resetForm(): void {
    this.emailForm.reset();
    this.emailForm.markAsPristine();
    this.emailForm.markAsUntouched();
    this.submitted = false;
    this.errorMessage = '';
  }

  // ใช้ RxJS timer (ไม่ใช่ setInterval) นับถอยหลัง cooldown การกด "ส่งลิงก์อีกครั้ง" — unsubscribe ใน ngOnDestroy เสมอ
  private startResendCooldown(): void {
    this.resendCooldown = RESEND_COOLDOWN_SECONDS;
    this.cooldownSub?.unsubscribe();
    this.cooldownSub = timer(1000, 1000).subscribe(() => {
      this.resendCooldown--;
      if (this.resendCooldown <= 0) {
        this.resendCooldown = 0;
        this.cooldownSub?.unsubscribe();
      }
    });
  }
}
