import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  ForgotPasswordRequest,
  ForgotPasswordResponse,
  ResetPasswordRequest,
  ResetPasswordResponse
} from '../../models/password-reset.model';

/** เรียก /api/auth/forgot-password และ /api/auth/reset-password — public endpoint ทั้งคู่ ไม่ต้อง login */
@Injectable({ providedIn: 'root' })
export class PasswordResetService {
  private readonly apiUrl = `${environment.apiUrl}/auth`;

  constructor(private http: HttpClient) {}

  forgotPassword(email: string): Observable<ForgotPasswordResponse> {
    const body: ForgotPasswordRequest = { email };
    return this.http.post<ForgotPasswordResponse>(`${this.apiUrl}/forgot-password`, body);
  }

  resetPassword(token: string, newPassword: string): Observable<ResetPasswordResponse> {
    const body: ResetPasswordRequest = { token, newPassword };
    return this.http.post<ResetPasswordResponse>(`${this.apiUrl}/reset-password`, body);
  }
}
