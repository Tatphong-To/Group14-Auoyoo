import { Component, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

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

export class PriceRangeComponent {
  @Input() floor = 0;
  @Input() ceiling = 50000;
  @Output() rangeChange = new EventEmitter<PriceRange>();

  minPrice = this.floor;
  maxPrice = this.ceiling;

  ngOnInit(): void {
    this.minPrice = this.floor;
    this.maxPrice = this.ceiling;
  }

  get minPercent(): number {
    return this.ceiling === this.floor ? 0 : ((this.minPrice - this.floor) / (this.ceiling - this.floor)) * 100;
  }

  get maxPercent(): number {
    return this.ceiling === this.floor ? 100 : ((this.maxPrice - this.floor) / (this.ceiling - this.floor)) * 100;
  }

  // ลากสไลเดอร์ min
  onMinSlide(): void {
    if (this.minPrice > this.maxPrice) this.minPrice = this.maxPrice;
    this.emitChange();
  }

  // ลากสไลเดอร์ max
  onMaxSlide(): void {
    if (this.maxPrice < this.minPrice) this.maxPrice = this.minPrice;
    this.emitChange();
  }

  // พิมพ์ในช่อง min
  onMinTyped(): void {
    this.minPrice = this.clamp(this.minPrice, this.floor, this.maxPrice);
    this.emitChange();
  }

  // พิมพ์ในช่อง max
  onMaxTyped(): void {
    this.maxPrice = this.clamp(this.maxPrice, this.minPrice, this.ceiling);
    this.emitChange();
  }

  private clamp(value: number, min: number, max: number): number {
    if (isNaN(value)) return min;
    return Math.min(Math.max(value, min), max);
  }

  private emitChange(): void {
    this.rangeChange.emit({ min: this.minPrice, max: this.maxPrice });
  }
}