import { Component, OnInit } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';

/**
 * Route entry point จากลิงก์รีเซ็ตรหัสผ่านในอีเมล เช่น /reset-password?token=xxxx
 * ไม่ใช่หน้าเว็บจริง — แค่หยิบ token จาก query param แล้วสั่งเปิด reset-password view ผ่าน
 * AuthModalService (host เดียวกับ Login/Register/Forgot) จากนั้น redirect ไปหน้าแรกทันที
 * ผลคือพื้นหลังหลัง modal คือหน้าเว็บปกติ (หน้าแรก) ไม่ใช่ Login modal ค้างอยู่ตามที่ระบุ
 */
@Component({
  selector: 'app-reset-password',
  standalone: true,
  imports: [],
  template: '',
})
export class ResetPasswordComponent implements OnInit {
  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private authModal: AuthModalService
  ) {}

  ngOnInit(): void {
    const token = this.route.snapshot.queryParamMap.get('token');
    this.authModal.open('reset', { resetToken: token });
    this.router.navigate(['/'], { replaceUrl: true });
  }
}
