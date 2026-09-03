import { Component } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { AuthService } from '../../auth.service';
import { Output, EventEmitter } from '@angular/core';

@Component({
  selector: 'app-login',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule],
  templateUrl: './login.component.html',
  styleUrls: ['./login.component.css'],
})
export class LoginComponent {
  // app.component.html ผูกไว้แล้ว: (close)="closeLoginModal()" (loginSuccess)="onLoginSuccess()"
  @Output() close = new EventEmitter<void>();
  @Output() loginSuccess = new EventEmitter<void>();

  form: FormGroup;
  errorMessage = '';
  isSubmitting = false;

  constructor(private fb: FormBuilder, private authService: AuthService) {
    this.form = this.fb.group({
      username: ['', Validators.required],
      password: ['', Validators.required],
      remember: [false],
    });
  }

  submit(): void {
    this.errorMessage = '';

    if (this.form.invalid) {
      this.errorMessage = 'กรุณากรอก Username และ Password';
      return;
    }

    const { username, password, remember } = this.form.value;
    this.isSubmitting = true;

    this.authService.login({ username, password }, remember).subscribe({
      next: () => {
        this.isSubmitting = false;
        this.loginSuccess.emit(); // แจ้ง app.component ว่า login สำเร็จ -> ให้ปิด modal
      },
      error: (err) => {
        this.isSubmitting = false;
        this.errorMessage = err.message;
      },
    });
  }
}