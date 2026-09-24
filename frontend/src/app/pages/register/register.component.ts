import { Component, EventEmitter, Output } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../services/authen/auth.service';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';
import { isUsernameValid, isPasswordValid, passwordErrors, getUsernameError } from '../../validators/auth.validators';

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

/**
 * เนื้อหาฟอร์ม Register — render อยู่ใน auth-modal-host เสมอ (ดู AuthModalHostComponent)
 * ไม่มี overlay/ปุ่มปิดของตัวเอง, "Back to Login" เรียก AuthModalService.switchTo() ตรง ๆ
 */
@Component({
  selector: 'app-register',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './register.component.html',
  styleUrl: './register.component.css'
})
export class RegisterComponent {
  username = '';
  email = '';
  password = '';
  confirmPassword = '';
  errorMessage = '';
  successMessage = '';
  loading = false;
  submitted = false;

  // ใช้กัน error โชว์แดงทันทีตอนฟอร์มยังว่าง ๆ — โชว์ก็ต่อเมื่อ blur ออกจากช่องนั้นแล้ว หรือกด submit แล้ว
  usernameTouched = false;
  emailTouched = false;
  passwordTouched = false;
  confirmTouched = false;
  usernameDirty = false;
  emailDirty = false;
  passwordDirty = false;
  confirmDirty = false;

  @Output() registerSuccess = new EventEmitter<void>();

  constructor(private authService: AuthService, private authModal: AuthModalService) {}

  get usernameError(): string | null {
    return getUsernameError(this.username);
  }

  get emailError(): string | null {
    if (!this.email.trim()) {
      return 'กรุณากรอก Email';
    }
    return EMAIL_RE.test(this.email.trim()) ? null : 'รูปแบบ Email ไม่ถูกต้อง';
  }

  get passwordErrorList(): string[] {
    return passwordErrors(this.password);
  }

  // ตรงกับ Password หรือไม่ — โชว์ทันทีที่พิมพ์ (real-time) ไม่ต้องรอ blur ตามที่ตกลงไว้ก่อนหน้า
  get passwordMismatch(): boolean {
    return this.confirmPassword.length > 0 && this.confirmPassword !== this.password;
  }

  get formValid(): boolean {
    return isUsernameValid(this.username)
      && !this.emailError
      && isPasswordValid(this.password)
      && this.confirmPassword.length > 0
      && !this.passwordMismatch;
  }

  showError(control: 'username' | 'email' | 'password' | 'confirmPassword'): boolean {
    const state = {
      username: [this.usernameTouched, this.usernameDirty, !!this.usernameError],
      email: [this.emailTouched, this.emailDirty, !!this.emailError],
      password: [this.passwordTouched, this.passwordDirty, this.passwordErrorList.length > 0],
      confirmPassword: [this.confirmTouched, this.confirmDirty, !this.confirmPassword || this.passwordMismatch]
    }[control];
    return state[2] && (this.submitted || (state[0] && state[1]));
  }

  onRegister(): void {
    // กด submit แล้ว ให้ error ทุกช่องที่ยังไม่ผ่านโชว์ขึ้นมาทันที (เผื่อ user ยังไม่เคย blur บางช่อง)
    this.submitted = true;
    this.errorMessage = '';
    this.successMessage = '';

    if (!this.formValid) {
      return;
    }

    const username = this.username.trim();
    const email = this.email.trim();

    this.loading = true;
    // AuthService.register() บันทึก session (token) ให้อัตโนมัติเมื่อสำเร็จ = auto-login ทันที
    this.authService.register(username, email, this.password, username).subscribe({
      next: () => {
        this.loading = false;
        this.successMessage = 'สมัครสมาชิกสำเร็จ กำลังเข้าสู่ระบบ...';
        setTimeout(() => this.registerSuccess.emit(), 600);
      },
      error: (err: HttpErrorResponse) => {
        this.loading = false;
        this.errorMessage = err.error?.message || 'สมัครสมาชิกไม่สำเร็จ';
      }
    });
  }

  onBackToLogin(): void {
    this.resetForm();
    this.authModal.switchTo('login');
  }

  resetForm(): void {
    this.username = this.email = this.password = this.confirmPassword = '';
    this.errorMessage = this.successMessage = '';
    this.submitted = this.usernameTouched = this.emailTouched = this.passwordTouched = this.confirmTouched = false;
    this.usernameDirty = this.emailDirty = this.passwordDirty = this.confirmDirty = false;
  }
}
