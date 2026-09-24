import { Component, EventEmitter, Output } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { AuthService } from '../../services/authen/auth.service';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';

/**
 * เนื้อหาฟอร์ม Login — render อยู่ใน auth-modal-host เสมอ (ดู AuthModalHostComponent)
 * ไม่มี overlay/ปุ่มปิดของตัวเอง, ไม่ navigate เปลี่ยนหน้าเวลาสลับไป Register/Forgot Password
 * แต่เรียก AuthModalService.switchTo() ตรง ๆ (host เดียวจัดการ modal ทั้งหมด กัน modal ซ้อนกัน)
 */
@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './login.component.html',
  styleUrl: './login.component.css'
})
export class LoginComponent {
  username = '';
  password = '';
  rememberMe = false;
  errorMessage = '';
  loading = false;
  submitted = false;

  // โชว์ error ใต้ช่องเมื่อ blur ออกจากช่องนั้นแล้ว หรือกด submit แล้ว (กันแดงทันทีตอนฟอร์มยังว่าง)
  usernameTouched = false;
  passwordTouched = false;
  usernameDirty = false;
  passwordDirty = false;

  @Output() loginSuccess = new EventEmitter<void>();

  constructor(private authService: AuthService, private authModal: AuthModalService) {}

  // หมายเหตุจงใจ: ช่อง Login ตรวจแค่ "ห้ามว่าง" เท่านั้น ไม่บังคับ pattern/ความยาวรหัสผ่านแบบ Register
  // เพราะ Login คือการยืนยันตัวตนกับ password ที่ "มีอยู่แล้ว" — ถ้าบังคับกฎ password ใหม่ (>=9 ตัว,
  // มีพิมพ์เล็ก/ใหญ่/อักขระพิเศษ) กับช่องนี้ด้วย จะทำให้ user เดิมที่สมัครไว้ก่อนกฎนี้ (เช่น password
  // สั้นกว่า 9 ตัว) ล็อกอินไม่ได้เลยทั้งที่รหัสผ่านถูกต้อง — ตั้งใจแยกออกจาก Register ที่เป็นการสร้าง
  // รหัสผ่านใหม่ ซึ่งบังคับกฎเต็มได้อย่างปลอดภัย
  get usernameError(): string | null {
    return this.username.trim() ? null : 'กรุณากรอก Username';
  }

  get passwordError(): string | null {
    return this.password ? null : 'กรุณากรอก Password';
  }

  get formValid(): boolean {
    return !this.usernameError && !this.passwordError;
  }

  showError(control: 'username' | 'password'): boolean {
    const invalid = control === 'username' ? !!this.usernameError : !!this.passwordError;
    const touched = control === 'username' ? this.usernameTouched : this.passwordTouched;
    const dirty = control === 'username' ? this.usernameDirty : this.passwordDirty;
    return invalid && (this.submitted || (dirty && touched));
  }

  onLogin(): void {
    this.submitted = true;
    this.errorMessage = '';

    if (!this.formValid) {
      return;
    }

    this.loading = true;

    this.authService.login(this.username, this.password, this.rememberMe).subscribe({
      next: () => {
        this.loading = false;
        this.loginSuccess.emit();
      },
      error: (err: HttpErrorResponse) => {
        this.loading = false;
        this.errorMessage = err.error?.message || 'เข้าสู่ระบบไม่สำเร็จ';
      }
    });
  }

  onSignUp(): void {
    this.resetForm();
    this.authModal.switchTo('register');
  }

  onForgotPassword(): void {
    this.resetForm();
    this.authModal.switchTo('forgot');
  }

  resetForm(): void {
    this.username = this.password = this.errorMessage = '';
    this.rememberMe = this.submitted = this.usernameTouched = this.passwordTouched = false;
    this.usernameDirty = this.passwordDirty = false;
  }
}
