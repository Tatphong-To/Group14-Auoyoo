import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute } from '@angular/router';
import { ProductService } from '../../services/product/product.service';
import { Product } from '../../models/product';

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
  imports: [CommonModule],
  templateUrl: './recommendations.component.html',
  styleUrl: './recommendations.component.css'
})
export class RecommendationsComponent implements OnInit {
  mode: 'compare' | 'search' | 'empty' = 'empty';
  searchQuery = '';
  loading = false;
  error = '';

  comparison: ComparisonData | null = null;

  constructor(private route: ActivatedRoute, private productService: ProductService) {}

  ngOnInit(): void {
    this.route.queryParams.subscribe(params => {
      const idsRaw = (params['ids'] ?? '').toString().trim();
      const q = (params['q'] ?? '').toString().trim();

      if (idsRaw) {
        const ids = idsRaw.split(',').map((s: string) => Number(s.trim())).filter((n: number) => Number.isInteger(n) && n > 0);
        this.mode = 'compare';
        this.loadComparison(ids);
      } else if (q) {
        this.mode = 'search';
        this.searchQuery = q;
      } else {
        this.mode = 'empty';
      }
    });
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
}
