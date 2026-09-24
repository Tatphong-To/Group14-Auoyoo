import { Component, HostListener, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Subscription } from 'rxjs';
import { AuthModalService, AuthView } from '../../services/auth-modal/auth-modal.service';
import { LoginComponent } from '../../pages/login/login.component';
import { RegisterComponent } from '../../pages/register/register.component';
import { ForgotPasswordModalComponent } from '../../forgot-password-modal/forgot-password-modal.component';
import { ResetPasswordModalComponent } from '../../reset-password-modal/reset-password-modal.component';
import { FavoriteService } from '../../services/favorite/favorite.service';
import { UserProfileService } from '../../services/user-profile/user-profile.service';

const CLOSE_ANIM_MS = 180;

/**
 * Host เดียวของ Login/Register/Forgot-password/Reset-password modal ทั้งระบบ
 * mount ครั้งเดียวที่ app.component.html — ไม่มี component ลูกไหนสร้าง overlay/ปุ่มปิดของตัวเองอีก
 * (login/register ใช้ [embedded]="true" เสมอที่นี่, forgot/reset-password-modal เป็น content-only แล้ว)
 *
 * overlay/กรอบ modal (.auth-modal-overlay/.auth-modal-box) mount ตาม "view ไม่ใช่ null หรือเปล่า" เท่านั้น
 * ไม่ถูกถอด/สร้างใหม่ตอนสลับระหว่าง view ต่าง ๆ (login -> forgot ฯลฯ) เลยไม่กะพริบ/ไม่มี overlay ซ้อน —
 * ที่ re-mount ทุกครั้งที่สลับคือแค่ .auth-modal-view (เนื้อหาข้างใน) ซึ่งมี fade สั้น ๆ ของตัวเอง
 */
@Component({
  selector: 'app-auth-modal-host',
  standalone: true,
  imports: [CommonModule, LoginComponent, RegisterComponent, ForgotPasswordModalComponent, ResetPasswordModalComponent],
  templateUrl: './auth-modal-host.component.html',
  styleUrl: './auth-modal-host.component.css'
})
export class AuthModalHostComponent implements OnInit, OnDestroy {
  /** view ที่ "แสดงอยู่จริง" ในเทมเพลต — ต่างจาก authModal.currentView ตรงที่จะ delay การเปลี่ยนเป็น null
   *  ไว้จนกว่า close animation จะเล่นจบ (ดู ngOnInit) */
  view: AuthView = null;
  reason: string | undefined;
  resetToken: string | null = null;
  closing = false;

  private sub = new Subscription();

  constructor(private authModal: AuthModalService, private favoriteService: FavoriteService, private userProfile: UserProfileService) {}

  ngOnInit(): void {
    this.sub.add(this.authModal.view$.subscribe(view => this.applyView(view)));
    this.sub.add(this.authModal.reason$.subscribe(r => (this.reason = r)));
    this.sub.add(this.authModal.resetToken$.subscribe(t => (this.resetToken = t)));
  }

  ngOnDestroy(): void {
    this.sub.unsubscribe();
    this.unlockBodyScroll();
  }

  @HostListener('document:keydown.escape')
  onEscapeKey(): void {
    if (this.authModal.currentView) {
      this.close();
    }
  }

  close(): void {
    this.authModal.close();
  }

  onLoginSuccess(): void {
    this.close();
    // ล็อกอินเสร็จ -> ดึงรายการโปรดของ user มา sync ทันที (behavior เดิมจาก AppComponent ย้ายมาไว้ที่นี่)
    this.favoriteService.load(true);
    this.userProfile.loadCurrentUser();
  }

  onRegisterSuccess(): void {
    // AuthService.register() auto-login ให้แล้ว (บันทึก token/session ตอนสมัครสำเร็จ)
    this.close();
    this.favoriteService.load(true);
    this.userProfile.loadCurrentUser();
  }

  private applyView(view: AuthView): void {
    if (view === null) {
      if (this.view === null) {
        return;
      }
      // ปิดจริง: เล่น fade+scale-out ก่อน ค่อยถอด content ทิ้งให้ทันอนิเมชันจบ
      this.closing = true;
      this.unlockBodyScroll();
      setTimeout(() => {
        this.view = null;
        this.closing = false;
      }, CLOSE_ANIM_MS);
      return;
    }

    // เปิดใหม่ หรือสลับ view (login -> forgot ฯลฯ) — เปลี่ยนทันที ไม่หน่วง กัน overlay กะพริบ
    this.closing = false;
    this.view = view;
    this.lockBodyScroll();
    this.focusFirstField();
  }

  private lockBodyScroll(): void {
    document.body.style.overflow = 'hidden';
  }

  private unlockBodyScroll(): void {
    document.body.style.overflow = '';
  }

  // โฟกัส "ช่องกรอกแรก" ของ view ใหม่ทุกครั้งที่เปิด/สลับ — รอ 1 tick ให้ Angular render เนื้อหาใหม่ก่อน
  // หา input ในเนื้อหา (.auth-modal-view) ก่อนเสมอ ไม่งั้นปุ่มปิด X ที่อยู่ต้น DOM ของกรอบจะโดน focus แทน
  // ถ้า view นั้นไม่มี input เลย (เช่น View C2/D ที่มีแต่ปุ่ม) ค่อย fallback ไปปุ่มหลักในเนื้อหาแทน
  private focusFirstField(): void {
    setTimeout(() => {
      const scope = document.querySelector<HTMLElement>('.auth-modal-view');
      const el = scope?.querySelector<HTMLElement>('input, button');
      el?.focus();
    });
  }
}
