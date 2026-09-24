import { Component, Input, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { PasswordResetService } from '../services/password-reset/password-reset.service';
import { AuthModalService } from '../services/auth-modal/auth-modal.service';

const PASSWORD_MIN_LENGTH = 8;

type ResetPasswordView = 'form' | 'invalid' | 'success';

/**
 * เนื้อหา "รีเซ็ตรหัสผ่าน" — View C (ตั้งรหัสผ่านใหม่) / View C2 (ลิงก์ไม่ถูกต้อง) / View D (สำเร็จ)
 * เรียก POST /api/auth/reset-password จริงผ่าน PasswordResetService
 * Content-only: ไม่มี overlay/กรอบ/ปุ่มปิดของตัวเอง — render อยู่ใน auth-modal-host เสมอ
 * (เปิดจาก pages/reset-password ที่ redirect ไป "/" แล้วสั่ง authModal.open('reset', {resetToken}))
 */
@Component({
  selector: 'app-reset-password-modal',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './reset-password-modal.component.html',
  styleUrl: './reset-password-modal.component.css'
})
export class ResetPasswordModalComponent implements OnInit {
  // token จาก reset link ในอีเมล (ผ่าน auth-modal-host ที่ได้มาจาก AuthModalService.resetToken$)
  // เช็ค "ไม่มี token เลย" ได้จริงฝั่ง frontend (ไม่ต้องพึ่ง backend) ส่วน token ผิด/ใช้แล้ว/หมดอายุ
  // ต้องรอ backend ตอบตอน submit ถึงจะรู้ (ดู onSubmit)
  @Input() token: string | null = null;

  view: ResetPasswordView = 'form';
  password = '';
  confirmPassword = '';
  showPassword = false;
  showConfirmPassword = false;
  passwordTouched = false;
  confirmTouched = false;
  loading = false;
  errorMessage = '';
  submitted = false;
  passwordDirty = false;
  confirmDirty = false;

  constructor(
    private passwordResetService: PasswordResetService,
    private authModal: AuthModalService,
    private router: Router
  ) {}

  ngOnInit(): void {
    this.view = this.token ? 'form' : 'invalid';
  }

  get passwordError(): string | null {
    if (!this.password) {
      return 'กรุณากรอกรหัสผ่านใหม่';
    }
    if (this.password.length < PASSWORD_MIN_LENGTH) {
      return `รหัสผ่านต้องมีอย่างน้อย ${PASSWORD_MIN_LENGTH} ตัวอักษร`;
    }
    return null;
  }

  get confirmError(): string | null {
    if (!this.confirmPassword) {
      return 'กรุณายืนยันรหัสผ่าน';
    }
    if (this.confirmPassword !== this.password) {
      return 'รหัสผ่านไม่ตรงกัน';
    }
    return null;
  }

  get formValid(): boolean {
    return !this.passwordError && !this.confirmError;
  }

  showError(control: 'password' | 'confirmPassword'): boolean {
    const invalid = control === 'password' ? !!this.passwordError : !!this.confirmError;
    const touched = control === 'password' ? this.passwordTouched : this.confirmTouched;
    const dirty = control === 'password' ? this.passwordDirty : this.confirmDirty;
    return invalid && (this.submitted || (dirty && touched));
  }

  togglePasswordVisibility(): void {
    this.showPassword = !this.showPassword;
  }

  toggleConfirmVisibility(): void {
    this.showConfirmPassword = !this.showConfirmPassword;
  }

  onSubmit(): void {
    this.submitted = true;
    this.errorMessage = '';

    if (!this.formValid || !this.token) {
      return;
    }

    this.loading = true;
    this.passwordResetService.resetPassword(this.token, this.password).subscribe({
      next: () => {
        this.loading = false;
        this.view = 'success';
      },
      error: (_err: HttpErrorResponse) => {
        // backend ตอบ error เดียวกันทั้ง token ไม่มี/ใช้แล้ว/หมดอายุ -> โชว์ View C2 เสมอ (ไม่แยกข้อความ)
        this.loading = false;
        this.view = 'invalid';
      }
    });
  }

  onRequestNewLink(): void {
    this.router.navigate(['/']);
    this.authModal.open('forgot');
  }

  onBackToLogin(): void {
    this.router.navigate(['/']);
    this.authModal.open('login');
  }
}
