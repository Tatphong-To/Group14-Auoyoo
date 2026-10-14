import { Component, OnDestroy, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ThaiDatePipe } from '../../pipes/thai-date.pipe';
import { ProductImageDirective } from '../../components/product-image/product-image.directive';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { Subscription, TimeoutError } from 'rxjs';
import { ProductService } from '../../services/product/product.service';
import {
  AI_MAX_MESSAGE_LENGTH, RecommendService, RecommendationCriteria, RecommendationResponse
} from '../../services/recommend/recommend.service';
import { AuthService } from '../../services/authen/auth.service';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';
import { Product } from '../../models/product';
import { UserProfileService } from '../../services/user-profile/user-profile.service';
import { DEFAULT_AVATAR } from '../../components/user-menu/user-menu.component';
import { AiChatPanelComponent } from './ai-chat-panel.component';

/** ข้อความหนึ่งรายการในแชท AI แนะนำสินค้า (โหมด default ของหน้านี้) */
export interface ChatMessage {
  role: 'bot' | 'user';
  text?: string;
  products?: Product[];
}

/** หนึ่งแถวของตารางเปรียบเทียบ — values เรียงตรงกับ products[] แบบ index-by-index */
export interface CompareAttribute {
  key: string;
  label: string;
  values: (string | number | null)[];
}

/** โครงสร้างข้อมูลเปรียบเทียบแบบ structured (array of objects) — พร้อมส่งต่อให้ LLM วิเคราะห์ */
export interface ComparisonData {
  products: Product[];
  attributes: CompareAttribute[];
}

@Component({
  selector: 'app-recommendations',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterLink, ProductImageDirective, ThaiDatePipe, AiChatPanelComponent],
  templateUrl: './recommendations.component.html',
  styleUrl: './recommendations.component.css'
})
export class RecommendationsComponent implements OnInit, OnDestroy {
  mode: 'compare' | 'empty' = 'empty';
  loading = false;
  error = '';

  comparison: ComparisonData | null = null;

  // ---- AI แนะนำสินค้า (mode default / 'empty') ----
  private readonly GUEST_QUOTA_KEY = 'aiGuestQuotaUsed';
  readonly guestQuotaMax = 5;
  readonly maxMessageLength = AI_MAX_MESSAGE_LENGTH;

  chatMessages: ChatMessage[] = [];
  chatInput = '';
  chatLoading = false;
  isLoggedIn = false;
  guestRemaining = this.guestQuotaMax;

  // เงื่อนไขที่ backend ใช้ค้นในคำตอบล่าสุด — ส่งกลับไปกับข้อความถัดไป ("หูฟัง" -> "งบไม่เกิน 2000" ยังเป็นหูฟัง)
  // backend เป็นคนรวม/ตรวจเงื่อนไขเอง หน้านี้แค่เก็บแล้วส่งคืน
  private chatContext: RecommendationCriteria | null = null;
  /** คำค้นจาก navbar ที่มาระหว่าง AI ยังตอบข้อความก่อนหน้าไม่เสร็จ — ส่งต่อทันทีที่ตอบเสร็จ */
  private pendingQuery: string | null = null;

  private authSub?: Subscription;
  private profileSub?: Subscription;
  /** รูปโปรไฟล์ผู้ใช้ในฟองข้อความ (รูปเดียวกับ navbar; guest/ไม่มีรูป = รูปเริ่มต้น) — เปลี่ยนรูปแล้วตามทันที */
  userAvatar = DEFAULT_AVATAR;

  constructor(
    private route: ActivatedRoute,
    private router: Router,
    private productService: ProductService,
    private recommendService: RecommendService,
    private authService: AuthService,
    private authModal: AuthModalService,
    private userProfile: UserProfileService
  ) {}

  ngOnInit(): void {
    this.isLoggedIn = this.authService.isLoggedIn();
    this.authSub = this.authService.loggedIn$.subscribe(loggedIn => this.isLoggedIn = loggedIn);
    this.profileSub = this.userProfile.currentUser$.subscribe(user => this.userAvatar = user?.avatarUrl || DEFAULT_AVATAR);
    this.guestRemaining = this.computeGuestRemaining();

    this.route.queryParams.subscribe(params => {
      const idsRaw = (params['ids'] ?? '').toString().trim();
      const q = (params['q'] ?? '').toString().trim();

      if (idsRaw) {
        const ids = idsRaw.split(',').map((s: string) => Number(s.trim())).filter((n: number) => Number.isInteger(n) && n > 0);
        this.mode = 'compare';
        this.loadComparison(ids);
      } else {
        this.mode = 'empty';
        this.initChat();
        if (q) this.askFromUrl(q);
      }
    });
  }

  ngOnDestroy(): void {
    this.authSub?.unsubscribe();
    this.profileSub?.unsubscribe();
  }

  private loadComparison(ids: number[]): void {
    if (ids.length === 0) {
      this.mode = 'empty';
      return;
    }
    this.loading = true;
    this.error = '';
    this.productService.compare(ids).subscribe({
      next: products => {
        this.comparison = this.buildComparison(products);
        this.loading = false;
      },
      error: () => {
        this.error = 'โหลดข้อมูลเปรียบเทียบไม่สำเร็จ';
        this.loading = false;
      }
    });
  }

  /** สร้าง structured comparison จาก products — ไม่ hardcode string, ดึงไปใช้ต่อได้ทันที */
  private buildComparison(products: Product[]): ComparisonData {
    const specParts = products.map(p => this.splitSpec(p.specification));
    const maxSpecRows = Math.max(0, ...specParts.map(parts => parts.length));

    const attributes: CompareAttribute[] = [
      { key: 'brand', label: 'แบรนด์', values: products.map(p => p.brand ?? null) },
      { key: 'category', label: 'หมวดหมู่', values: products.map(p => p.category ?? null) },
      { key: 'priceMin', label: 'ราคาต่ำสุด (บาท)', values: products.map(p => p.priceMin ?? null) },
      { key: 'priceMax', label: 'ราคาสูงสุด (บาท)', values: products.map(p => p.priceMax ?? null) },
      { key: 'source', label: 'แหล่งข้อมูล', values: products.map(p => p.source ?? null) },
      { key: 'specification', label: 'สเปกเต็ม', values: products.map(p => p.specification ?? null) }
    ];

    // แตกสเปกเป็นแถวย่อย เทียบ column-by-column ตามตำแหน่ง
    for (let i = 0; i < maxSpecRows; i++) {
      attributes.push({
        key: `spec_${i + 1}`,
        label: `สเปก #${i + 1}`,
        values: specParts.map(parts => parts[i] ?? null)
      });
    }

    return { products, attributes };
  }

  private splitSpec(spec?: string): string[] {
    if (!spec) {
      return [];
    }
    return spec.split('/').map(s => s.trim()).filter(Boolean);
  }

  priceLabel(p: Product): string {
    const value = p.priceMin ?? p.priceMax ?? 0;
    return `฿${value.toLocaleString('th-TH')}`;
  }

  // ---- AI แนะนำสินค้า ----

  private initChat(): void {
    if (this.chatMessages.length > 0) {
      return;
    }
    this.chatMessages.push({
      role: 'bot',
      text: 'สวัสดีครับ วันนี้อยากให้เราช่วยแนะนำอุปกรณ์แบบไหนหรอครับ'
    });
  }

  /** เริ่มแชทใหม่ — ล้างทั้งข้อความและเงื่อนไขเดิม ข้อความถัดไปจึงไม่ถูกตีความต่อจากหัวข้อเก่า (ไม่คืนโควตา guest) */
  newChat(): void {
    if (this.chatLoading) {
      return; // กันคำตอบของ request ที่ค้างอยู่ไปโผล่ในแชทใหม่
    }
    this.chatMessages = [];
    this.chatInput = '';
    this.chatContext = null;
    this.initChat();
  }

  /**
   * ?q=คำค้น (ช่องค้นหา navbar / กดรายการในหน้าประวัติ) -> ส่งเป็นข้อความในแชทเหมือนผู้ใช้พิมพ์เอง
   * ต่อท้ายแชทเดิม ไม่ล้างแชท แล้วลบ ?q= ออกจาก URL (replaceUrl) -> รีเฟรชแล้วไม่ส่งซ้ำ
   */
  private askFromUrl(q: string): void {
    this.router.navigate([], { relativeTo: this.route, queryParams: { q: null }, queryParamsHandling: 'merge', replaceUrl: true });
    if (this.chatLoading) {
      this.pendingQuery = q;
      return;
    }
    this.sendText(q);
  }

  canUseAi(): boolean {
    return this.isLoggedIn || this.guestRemaining > 0;
  }

  sendQuery(): void {
    this.sendText(this.chatInput);
  }

  private sendText(raw: string): void {
    const text = raw.trim();
    if (!text || this.chatLoading) {
      return;
    }
    if (!this.canUseAi()) {
      // โควตา guest หมด: เก็บข้อความไว้ในช่องพิมพ์ ล็อกอินแล้วกดส่งต่อได้เลย
      this.chatInput = text;
      this.requireLoginForAi();
      return;
    }
    this.chatMessages.push({ role: 'user', text });
    this.chatInput = '';
    this.chatLoading = true;
    this.recommendService.query(text, this.chatContext).subscribe({
      next: res => this.handleAiResponse(res),
      error: err => this.handleAiError(err)
    });
  }

  autoRecommend(): void {
    if (this.chatLoading) {
      return;
    }
    if (!this.canUseAi()) {
      this.requireLoginForAi();
      return;
    }
    this.chatMessages.push({ role: 'user', text: 'แนะนำอัตโนมัติ' });
    // ผลอัตโนมัติไม่ได้มาจากเงื่อนไขที่ผู้ใช้พิมพ์ — ข้อความถัดไปเริ่มนับใหม่ ไม่ต่อจากหัวข้อก่อนหน้า
    this.chatContext = null;
    this.chatLoading = true;
    this.recommendService.getAuto().subscribe({
      next: res => this.handleAiResponse(res),
      error: err => this.handleAiError(err)
    });
  }

  requireLoginForAi(): void {
    this.authModal.open('login', { reason: 'เข้าสู่ระบบเพื่อใช้งาน AI แนะนำสินค้าต่อ' });
  }

  private handleAiResponse(res: RecommendationResponse): void {
    this.chatLoading = false;
    this.sendPendingAfter(() => this.showAiResponse(res));
  }

  private showAiResponse(res: RecommendationResponse): void {
    this.recordGuestUsage();
    // ได้ criteria = backend ค้นจริงตามเงื่อนไขนี้ -> ใช้ต่อ; ไม่ได้ (ถามกลับ/ไม่เข้าใจ) -> เก็บของเดิมไว้ ผู้ใช้ตอบต่อจากหัวข้อเดิมได้
    if (res.criteria) {
      this.chatContext = res.criteria;
    }

    if (!res.understood) {
      this.chatMessages.push({ role: 'bot', text: res.message ?? 'ไม่เข้าใจคำขอ กรุณาระบุประเภทสินค้า' });
      return;
    }
    // message = ข้อความแจ้งคงที่จาก backend (เช่น "ไม่พบแบรนด์ X ในระบบ...") แสดงก่อนคำอธิบายของ AI
    const text = [res.message, res.narration].filter(Boolean).join('\n\n');
    this.chatMessages.push({ role: 'bot', text, products: res.products });
  }

  private handleAiError(err: unknown): void {
    this.chatLoading = false;
    this.sendPendingAfter(() => this.chatMessages.push({ role: 'bot', text: this.aiErrorText(err) }));
  }

  /** แสดงคำตอบก่อน แล้วค่อยส่งคำค้นที่รอคิวอยู่ (ถ้ามี) — ลำดับในแชทจึงเป็น ถาม-ตอบ-ถาม */
  private sendPendingAfter(show: () => void): void {
    show();
    const next = this.pendingQuery;
    this.pendingQuery = null;
    if (next) this.sendText(next);
  }

  /** ข้อความแจ้งผู้ใช้ตามชนิด error — ใช้ข้อความภาษาไทยจาก backend ถ้ามี (429/503/400 ส่ง message มาให้แล้ว) */
  private aiErrorText(err: unknown): string {
    if (err instanceof TimeoutError) {
      return 'AI ใช้เวลาตอบนานเกินไป กรุณาลองใหม่อีกครั้ง';
    }
    if (!(err instanceof HttpErrorResponse)) {
      return 'เกิดข้อผิดพลาด กรุณาลองใหม่อีกครั้ง';
    }
    const serverMessage = typeof err.error?.message === 'string' ? err.error.message : null;
    switch (err.status) {
      case 0:
        return 'เชื่อมต่อเซิร์ฟเวอร์ไม่ได้ กรุณาตรวจสอบอินเทอร์เน็ตแล้วลองใหม่อีกครั้ง';
      case 400:
        return serverMessage ?? 'คำขอไม่ถูกต้อง กรุณาลองพิมพ์ใหม่อีกครั้ง';
      case 429:
        return serverMessage ?? 'คุณใช้งานบ่อยเกินไป กรุณารอสักครู่แล้วลองใหม่อีกครั้ง';
      case 503:
        return serverMessage ?? 'บริการ AI ไม่พร้อมใช้งานในขณะนี้ กรุณาลองใหม่อีกครั้ง';
      default:
        return 'บริการ AI ไม่พร้อมใช้งานในขณะนี้ กรุณาลองใหม่อีกครั้ง';
    }
  }

  private recordGuestUsage(): void {
    if (this.isLoggedIn) {
      return;
    }
    const used = this.readGuestUsed() + 1;
    this.writeGuestUsed(used);
    this.guestRemaining = Math.max(0, this.guestQuotaMax - used);
  }

  private computeGuestRemaining(): number {
    return Math.max(0, this.guestQuotaMax - this.readGuestUsed());
  }

  private readGuestUsed(): number {
    try {
      const raw = localStorage.getItem(this.GUEST_QUOTA_KEY);
      const n = raw ? parseInt(raw, 10) : 0;
      return Number.isFinite(n) && n > 0 ? n : 0;
    } catch {
      return 0;
    }
  }

  private writeGuestUsed(used: number): void {
    try {
      localStorage.setItem(this.GUEST_QUOTA_KEY, String(used));
    } catch {
      /* storage เต็ม/ปิดใช้งาน — ปล่อยผ่าน ยังทำงานใน memory ได้ */
    }
  }
}
