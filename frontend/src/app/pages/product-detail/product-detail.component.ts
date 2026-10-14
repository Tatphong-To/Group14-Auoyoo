import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ThaiDatePipe } from '../../pipes/thai-date.pipe';
import { ProductImageDirective } from '../../components/product-image/product-image.directive';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ProductService } from '../../services/product/product.service';
import { Product } from '../../models/product';
import { storeDisplayName, storeLinkLabel } from '../../config/stores';
import { brandLabel } from '../../config/brand-label';
import { SeoService, truncateText } from '../../services/seo/seo.service';
import { formatThaiDate } from '../../pipes/thai-date.pipe';
import { HistoryService } from '../../services/history/history.service';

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

  constructor(private route: ActivatedRoute, private productService: ProductService, private seo: SeoService,
              private history: HistoryService) {}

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
        // ประวัติการเข้าชม (หน้า /history) — service บันทึกเฉพาะตอนล็อกอิน
        this.history.recordView(p.id);
        this.seo.setPage({
          title: `${p.productName} - ราคาและสเปก | AuoYoo`,
          description: productDescription(p, this.price),
          canonicalPath: `/products/${p.id}`
        });
      },
      error: () => {
        this.error = 'ไม่พบสินค้านี้';
        this.loading = false;
        this.seo.setPage({ title: 'ไม่พบสินค้า | AuoYoo', description: 'ไม่พบสินค้านี้ใน AuoYoo', noindex: true });
      }
    });
  }

  /** "ดูที่ร้าน JIB" / "ดูที่ร้าน Advice" / "ดูที่ร้าน Banana IT" */
  get storeLabel(): string {
    return storeLinkLabel(this.product?.source);
  }

  /** แบรนด์จากร้าน หรือที่ backend หาจากชื่อสินค้า; หาไม่เจอ = "ไม่ระบุแบรนด์" */
  get brandText(): string {
    return brandLabel(this.product?.brand);
  }

  get price(): string {
    const v = this.product?.priceMin ?? this.product?.priceMax ?? 0;
    return `฿${v.toLocaleString('th-TH')}`;
  }
}

/** meta description ของหน้าสินค้า: ชื่อ ราคา (ณ วันที่) ร้าน และสเปกย่อ — ไม่ซ้ำกันเพราะมีชื่อ/สเปกของสินค้านั้น */
function productDescription(p: Product, price: string): string {
  const date = formatThaiDate(p.priceAsOf);
  const store = storeDisplayName(p.source);
  const parts = [
    `${p.productName} ราคา ${price}${date ? ` (ณ วันที่ ${date})` : ''}`,
    store ? `จากร้าน ${store}` : '',
    p.specification ? `สเปก: ${p.specification}` : 'ดูสเปกและเปรียบเทียบกับรุ่นอื่นใน AuoYoo'
  ];
  return truncateText(parts.filter(Boolean).join(' '));
}
