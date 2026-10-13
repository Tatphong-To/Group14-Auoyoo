import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ThaiDatePipe } from '../../pipes/thai-date.pipe';
import { ProductImageDirective } from '../../components/product-image/product-image.directive';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ProductService } from '../../services/product/product.service';
import { Product } from '../../models/product';
import { storeLinkLabel } from '../../config/stores';

/**
 * STUB — หน้ารายละเอียดสินค้า
 * ตอนนี้ทำแค่รับ :id จาก route แล้วดึงข้อมูลสินค้ามาแสดงแบบพื้นฐาน
 * ยังไม่มี requirement เต็มของหน้านี้ (แกลเลอรีรูป, สเปกละเอียด, ประวัติราคา, ปุ่ม action ฯลฯ)
 */
@Component({
  selector: 'app-product-detail',
  standalone: true,
  imports: [CommonModule, RouterLink, ProductImageDirective, ThaiDatePipe],
  templateUrl: './product-detail.component.html',
  styleUrl: './product-detail.component.css'
})
export class ProductDetailComponent implements OnInit {
  id: number | null = null;
  product: Product | null = null;
  loading = false;
  error = '';

  constructor(private route: ActivatedRoute, private productService: ProductService) {}

  ngOnInit(): void {
    this.route.paramMap.subscribe(params => {
      const raw = params.get('id');
      this.id = raw ? Number(raw) : null;
      if (this.id && Number.isInteger(this.id)) {
        this.fetch(this.id);
      } else {
        this.error = 'รหัสสินค้าไม่ถูกต้อง';
      }
    });
  }

  private fetch(id: number): void {
    this.loading = true;
    this.error = '';
    this.productService.getById(id).subscribe({
      next: p => {
        this.product = p;
        this.loading = false;
      },
      error: () => {
        this.error = 'ไม่พบสินค้านี้';
        this.loading = false;
      }
    });
  }

  /** "ดูที่ร้าน JIB" / "ดูที่ร้าน Advice" / "ดูที่ร้าน Banana IT" */
  get storeLabel(): string {
    return storeLinkLabel(this.product?.source);
  }

  get price(): string {
    const v = this.product?.priceMin ?? this.product?.priceMax ?? 0;
    return `฿${v.toLocaleString('th-TH')}`;
  }
}
