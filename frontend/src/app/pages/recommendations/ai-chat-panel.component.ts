import {
  AfterViewChecked, Component, ElementRef, EventEmitter, Input, OnChanges, Output, SimpleChanges, ViewChild
} from '@angular/core';
import { CommonModule } from '@angular/common';
import { ProductCardComponent } from '../category/product-card/product-card.component';
import { ChatMessage } from './recommendations.component';

/** ช่องพิมพ์ขยายตามข้อความได้ไม่เกินนี้ */
const MAX_INPUT_LINES = 5;
/** อยู่ห่างก้นรายการไม่เกินนี้ (px) = ถือว่ากำลังดูข้อความล่าสุด -> เลื่อนตามข้อความใหม่ */
const NEAR_BOTTOM_PX = 80;

/**
 * หน้าตาของแชท AI แนะนำสินค้า (แสดงผลอย่างเดียว — ตรรกะทั้งหมดอยู่ที่ RecommendationsComponent)
 *  - ยังไม่เริ่มแชท: โลโก้ + หัวข้อ + คำอธิบาย + ปุ่มแนะนำอัตโนมัติ
 *  - กำลังแชท: ฟองข้อความ AI (ซ้าย) / ผู้ใช้ (ขวา, รูปโปรไฟล์จริง) + การ์ดสินค้าแถวเลื่อนแนวนอน
 *  - ช่องพิมพ์ textarea: Enter = ส่ง, Shift+Enter = ขึ้นบรรทัดใหม่, ขยายได้ไม่เกิน 5 บรรทัด
 */
@Component({
  selector: 'app-ai-chat-panel',
  standalone: true,
  imports: [CommonModule, ProductCardComponent],
  templateUrl: './ai-chat-panel.component.html',
  styleUrl: './ai-chat-panel.component.css'
})
export class AiChatPanelComponent implements OnChanges, AfterViewChecked {
  @Input() messages: ChatMessage[] = [];
  @Input() loading = false;
  @Input() isLoggedIn = false;
  @Input() guestRemaining = 0;
  @Input() guestQuotaMax = 5;
  @Input() userAvatar = '/images/default-avatar.svg';
  @Input() maxLength = 300;
  @Input() input = '';

  @Output() inputChange = new EventEmitter<string>();
  @Output() send = new EventEmitter<void>();
  @Output() auto = new EventEmitter<void>();
  @Output() newChat = new EventEmitter<void>();
  @Output() login = new EventEmitter<void>();

  @ViewChild('log') private log?: ElementRef<HTMLElement>;
  @ViewChild('box') private box?: ElementRef<HTMLTextAreaElement>;

  avatarFailed = false;
  private stickToBottom = true;
  private pendingScroll = false;

  /** ยังไม่เริ่มแชท = มีแค่ข้อความทักทายของบอท (ไม่แสดงฟองทักทายซ้ำกับหัวข้อ) */
  get started(): boolean {
    return this.messages.length > 1 || this.loading;
  }

  get quotaOut(): boolean {
    return !this.isLoggedIn && this.guestRemaining <= 0;
  }

  get canSend(): boolean {
    return !this.loading && !!this.input.trim() && !this.quotaOut;
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['messages'] || changes['loading']) this.pendingScroll = true;
    if (changes['userAvatar']) this.avatarFailed = false;
    if (changes['input']) queueMicrotask(() => this.autoGrow());
  }

  /** ข้อความใหม่ -> เลื่อนลงล่างสุด เว้นแต่ผู้ใช้เลื่อนขึ้นไปอ่านข้อความเก่าอยู่ */
  ngAfterViewChecked(): void {
    if (!this.pendingScroll) return;
    this.pendingScroll = false;
    const el = this.log?.nativeElement;
    if (el && this.stickToBottom) el.scrollTop = el.scrollHeight;
  }

  onScroll(): void {
    const el = this.log?.nativeElement;
    if (el) this.stickToBottom = el.scrollHeight - el.scrollTop - el.clientHeight <= NEAR_BOTTOM_PX;
  }

  onInput(event: Event): void {
    this.inputChange.emit((event.target as HTMLTextAreaElement).value);
    this.autoGrow();
  }

  onKeydown(event: KeyboardEvent): void {
    // ระหว่างพิมพ์ภาษาไทยด้วย IME ยังไม่ส่ง
    if (event.key !== 'Enter' || event.shiftKey || event.isComposing) return;
    event.preventDefault();
    this.submit();
  }

  submit(): void {
    if (!this.canSend) return;
    this.stickToBottom = true;
    this.send.emit();
  }

  /** textarea สูงตามข้อความ ไม่เกิน 5 บรรทัด */
  private autoGrow(): void {
    const el = this.box?.nativeElement;
    if (!el) return;
    const line = parseFloat(getComputedStyle(el).lineHeight) || 22;
    el.style.height = 'auto';
    el.style.height = `${Math.min(el.scrollHeight, line * MAX_INPUT_LINES + 4)}px`;
  }

  trackByIndex(index: number): number {
    return index;
  }
}
