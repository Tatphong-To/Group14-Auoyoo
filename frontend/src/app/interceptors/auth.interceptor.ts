import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { AuthService } from '../services/authen/auth.service';

// endpoint สาธารณะที่ผู้ใช้ยังไม่ login (ลืมรหัสผ่าน/รีเซ็ตรหัสผ่าน) — ห้ามแนบ Authorization header
// แม้ในเครื่องนี้จะมี token เก่าจากบัญชีอื่นค้างอยู่ใน storage ก็ตาม
const PUBLIC_AUTH_ENDPOINTS = ['/api/auth/forgot-password', '/api/auth/reset-password'];

export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const isPublicAuthEndpoint = PUBLIC_AUTH_ENDPOINTS.some(path => request.url.includes(path));
  const token = isPublicAuthEndpoint ? null : inject(AuthService).getToken();

  return next(token
    ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } })
    : request);
};
