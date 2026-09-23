import { Component, EventEmitter, Input, Output, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subject } from 'rxjs';
import { debounceTime, distinctUntilChanged } from 'rxjs/operators';

export interface PriceRange {
  min: number;
  max: number;
}

@Component({
  selector: 'app-price-range',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './price-range.component.html',
  styleUrls: ['./price-range.component.css']
})
export class PriceRangeComponent implements OnInit {
  @Input() floor = 0;
  @Input() ceiling = 50000;
  @Output() rangeChange = new EventEmitter<PriceRange>();

  // ทุกครั้งที่ลาก/พิมพ์ ค่าจะถูก push เข้ามาที่นี่ก่อนเสมอ
  private priceRangeSubject = new Subject<PriceRange>();

  minPrice = this.floor;
  maxPrice = this.ceiling;
  activeThumb: 'min' | 'max' | null = null;

  ngOnInit() {
    this.priceRangeSubject
      .pipe(
        debounceTime(300), // รอให้ผู้ใช้หยุดลาก/หยุดพิมพ์ 300ms ก่อนค่อยยิงออกจริง
        distinctUntilChanged((a, b) => a.min === b.min && a.max === b.max)
      )
      .subscribe(range => {
        this.rangeChange.emit(range); // ยิงออกไป parent แค่ตอนนี้ที่เดียว
      });
  }

  get minPercent(): number {
    return this.ceiling === this.floor ? 0 : ((this.minPrice - this.floor) / (this.ceiling - this.floor)) * 100;
  }

  get maxPercent(): number {
    return this.ceiling === this.floor ? 100 : ((this.maxPrice - this.floor) / (this.ceiling - this.floor)) * 100;
  }

  get fillTransform(): string {
    return `translateX(${this.minPercent}%)`;
  }

  get fillWidth(): string {
    return `${this.maxPercent - this.minPercent}%`;
  }

  setActive(thumb: 'min' | 'max'): void {
    this.activeThumb = thumb;
  }

  clearActive(): void {
    this.activeThumb = null;
  }

  // ลากสไลเดอร์ min — อัปเดตค่า/ตำแหน่ง thumb ทันที (ลื่น) แต่ "แจ้ง parent" แบบ debounce
  onMinSlide(): void {
    if (this.minPrice > this.maxPrice) this.minPrice = this.maxPrice;
    this.pushChange();
  }

  onMaxSlide(): void {
    if (this.maxPrice < this.minPrice) this.maxPrice = this.minPrice;
    this.pushChange();
  }

  onMinTyped(): void {
    this.minPrice = this.clamp(this.minPrice, this.floor, this.maxPrice);
    this.pushChange();
  }

  onMaxTyped(): void {
    this.maxPrice = this.clamp(this.maxPrice, this.minPrice, this.ceiling);
    this.pushChange();
  }

  private clamp(value: number, min: number, max: number): number {
    if (isNaN(value)) return min;
    return Math.min(Math.max(value, min), max);
  }

  // ไม่ emit ตรง ๆ แล้ว ส่งเข้า Subject ให้ debounce ก่อนเสมอ
  private pushChange(): void {
    this.priceRangeSubject.next({ min: this.minPrice, max: this.maxPrice });
  }
}