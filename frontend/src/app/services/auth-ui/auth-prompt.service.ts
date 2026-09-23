import { Injectable } from '@angular/core';
import { Observable, Subject } from 'rxjs';

/**
 * สะพานให้ component ที่อยู่ลึก ๆ (เช่น product-card) สั่งเปิด login modal ที่ AppComponent เป็นเจ้าของได้
 * โดยไม่ต้อง @Output ไล่ขึ้นไปทีละชั้น
 */
@Injectable({ providedIn: 'root' })
export class AuthPromptService {
  private readonly requireLoginSubject = new Subject<string | undefined>();

  /** AppComponent subscribe ตัวนี้เพื่อเปิด modal; ค่า string ที่ส่งมาคือข้อความอธิบายเหตุผล (optional) */
  readonly requireLogin$: Observable<string | undefined> = this.requireLoginSubject.asObservable();

  requireLogin(reason?: string): void {
    this.requireLoginSubject.next(reason);
  }
}
