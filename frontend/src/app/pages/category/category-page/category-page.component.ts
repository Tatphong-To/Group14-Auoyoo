import { Component, OnInit } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { combineLatest } from 'rxjs';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { CategoryTreeComponent } from '../category-tree/category-tree.component';
import { ProductCardComponent } from '../product-card/product-card.component';
import { PriceRange, PriceRangeComponent } from '../price-range/price-range.component';
import { CategoryService } from '../../../services/category/category.service';
import { ProductService } from '../../../services/product/product.service';
import { Category } from '../../../models/category';
import { Product } from '../../../models/product';
import { SeoService } from '../../../services/seo/seo.service';
import { CATEGORY_INDEX_SEO } from '../../../services/seo/page-seo';
import { HistoryService } from '../../../services/history/history.service';

export type PageItem = number | '...';

/**
 * URL หมวดภาษาไทยแบบเก่า (ลิงก์หน้าหลักเดิม / ลิงก์ที่ถูกแชร์ไปแล้ว) -> slug ใหม่
 * นอกจากนี้ ถ้า slug ตรงกับ "ชื่อหมวด" ใน DB (เช่น /category/โน้ตบุ๊ค) ก็พาไป slug ของหมวดนั้นให้เอง
 */
export const LEGACY_CATEGORY_SLUGS: Record<string, string> = {
  'โน้ตบุ๊ก': 'notebook',
  'เครื่องเสียง': 'headphone',
  'เครื่องพิมพ์': 'printer',
  'อุปกรณ์เสริม': 'accessories',
  'คีย์บอร์ด-เมาส์': 'keyboard'
};

/** หา node แรกในต้นไม้หมวดที่ตรงเงื่อนไข */
function findNode(nodes: Category[], match: (node: Category) => boolean): Category | undefined {
  for (const node of nodes) {
    if (match(node)) return node;
    const child = findNode(node.children ?? [], match);
    if (child) return child;
  }
  return undefined;
}

@Component({
  selector: 'app-category-page',
  standalone: true,
  imports: [CommonModule, FormsModule, CategoryTreeComponent, ProductCardComponent, PriceRangeComponent],
  templateUrl: './category-page.component.html',
  styleUrls: ['./category-page.component.css']
})
export class CategoryPageComponent implements OnInit {
  categories: Category[] = [];
  products: Product[] = [];
  selectedCategoryKey: string | null = null;
  selectedBrands = new Set<string>();
  minPrice = 0;
  maxPrice = 50000;
  searchKeyword = '';
  currentPage = 0;
  totalPages = 0;
  pageSize = 9;
  loading = false;

  /** slug ใน URL /category/{slug} (null = /category ทุกหมวด) */
  private slug: string | null = null;
  private treeLoaded = false;
  private routeApplied = false;
  /** คำค้นใน URL ที่ใช้ค้นไปแล้ว */
  private appliedKeyword = '';

  constructor(
    private categoryService: CategoryService,
    private productService: ProductService,
    private route: ActivatedRoute,
    private router: Router,
    private seo: SeoService,
    private history: HistoryService
  ) {}

  /**
   * หมวดที่เลือกมาจาก URL: /category = ทุกหมวด, /category/notebook = โน้ตบุ๊ค ฯลฯ
   * (แต่ละหมวดมี URL/title ของตัวเอง ให้ Google เก็บแยกหน้าได้ และตรงกับ sitemap.xml)
   * /category/{slug} ต้องรอรายการหมวดจาก backend ก่อนถึงจะรู้ว่า slug นั้นคือหมวดไหน
   */
  ngOnInit(): void {
    this.categoryService.getCategoryTree().subscribe(tree => {
      this.categories = tree;
      this.treeLoaded = true;
      if (this.slug) this.applySlug();
    });
    // slug + คำค้น (/category?q=...) อ่านจาก observable ทั้งคู่ — ตอนสร้าง component ใหม่ snapshot.queryParamMap อาจยังเป็นค่าเก่า
    combineLatest([this.route.paramMap, this.route.queryParamMap]).subscribe(([params, query]) => {
      const slug = params.get('slug');
      const keyword = query.get('q') ?? '';
      const slugChanged = !this.routeApplied || slug !== this.slug;
      this.routeApplied = true;
      this.slug = slug;
      if (!slug) {
        // /category หรือ /category?q=คำค้น (เช่น กดค้นหาอีกครั้งจากหน้าประวัติ)
        if (slugChanged || keyword !== this.appliedKeyword) {
          this.searchKeyword = keyword;
          this.appliedKeyword = keyword;
          if (slugChanged) this.selectCategory(null);
          else this.resetFiltersAndLoad();
        }
      } else if (slugChanged && this.treeLoaded) {
        this.applySlug();
      }
    });
  }

  /**
   * ค้นหาด้วยคำ: ล้าง filter หมวดหมู่/แบรนด์เดิมทิ้ง ไม่ให้ค้างซ้อนกับคำค้นหา
   * คำค้นอยู่ใน URL (/category?q=...) -> รีเฟรช/แชร์ลิงก์/กดซ้ำจากหน้าประวัติได้; บันทึกประวัติเฉพาะตอนล็อกอิน
   */
  onSearch(): void {
    const keyword = this.searchKeyword.trim();
    this.history.recordSearch(keyword);
    if (!this.slug && keyword === this.appliedKeyword) {
      this.searchKeyword = keyword;
      this.resetFiltersAndLoad();
      return;
    }
    // จากหน้าหมวด (/category/{slug}) กลับไป "ทุกหมวด" พร้อมคำค้น
    this.router.navigate(['/category'], { queryParams: keyword ? { q: keyword } : {} });
  }

  private resetFiltersAndLoad(): void {
    this.selectedCategoryKey = null;
    this.selectedBrands.clear();
    this.currentPage = 0;
    this.loadProducts();
  }

  /** คลิกหมวดใน sidebar -> เปลี่ยน URL เป็น /category/{slug} (ปุ่มย้อนกลับ/แชร์ลิงก์/Google ใช้ได้) */
  onCategorySelect(categoryKey: string | null): void {
    const target = categoryKey ? findNode(this.categories, n => n.categoryKey === categoryKey)?.slug ?? null : null;
    if (target === this.slug) {
      this.selectCategory(categoryKey); // URL เดิม -> paramMap ไม่ยิงซ้ำ เลือกตรงนี้เลย
      return;
    }
    this.router.navigate(target ? ['/category', target] : ['/category']);
  }

  private applySlug(): void {
    const node = findNode(this.categories, n => !!n.slug && n.slug === this.slug);
    if (!node) {
      // URL ภาษาไทยแบบเก่า -> เปลี่ยน URL เป็น slug ใหม่ (replaceUrl: ปุ่มย้อนกลับไม่วนกลับมาหน้าเก่า)
      const legacy = this.slug ? LEGACY_CATEGORY_SLUGS[this.slug]
        ?? findNode(this.categories, n => !!n.slug && n.name === this.slug)?.slug : undefined;
      if (legacy) {
        this.router.navigate(['/category', legacy], { replaceUrl: true });
        return;
      }
      // slug ไม่รู้จัก (เช่นลิงก์เก่า) -> แสดงทุกหมวด และบอก Google ว่าหน้าหลักคือ /category
      this.selectCategory(null);
      this.seo.setPage(CATEGORY_INDEX_SEO);
      return;
    }
    this.selectCategory(node.categoryKey ?? null);
    this.seo.setPage({
      title: `${node.name} แนะนำและเปรียบเทียบ | AuoYoo`,
      description: `เปรียบเทียบราคาและสเปก${node.name}${node.count ? ` ${node.count.toLocaleString('th-TH')} รายการ` : ''} `
        + 'จากร้าน JIB, Advice และ Banana IT กรองตามแบรนด์และงบประมาณ พร้อม AI ช่วยแนะนำ',
      canonicalPath: `/category/${node.slug}`
    });
  }

  private selectCategory(categoryKey: string | null): void {
    if (this.selectedCategoryKey !== categoryKey) {
      this.selectedCategoryKey = categoryKey;
      this.selectedBrands.clear();
    }
    this.currentPage = 0;
    this.loadProducts();
  }

  onBrandToggle(event: { brand: string; checked: boolean }): void {
    if (event.checked) {
      this.selectedBrands.add(event.brand);
    } else {
      this.selectedBrands.delete(event.brand);
    }
    this.currentPage = 0;
    this.loadProducts();
  }

  onPriceRangeChange(range: PriceRange): void {
    this.minPrice = range.min;
    this.maxPrice = range.max;
    this.currentPage = 0;
    this.loadProducts();
  }

  goToPage(page: PageItem): void {
    if (page === '...') return;
    if (page < 0 || page >= this.totalPages) return;
    this.currentPage = page;
    this.loadProducts();
  }

  trackByProductId(index: number, product: Product): number | string {
    return product.id; // ปรับ field ให้ตรงกับ id จริงใน model Product
  }

  get pageItems(): PageItem[] {
    return this.buildPageItems(this.currentPage, this.totalPages);
  }

  private buildPageItems(current: number, total: number): PageItem[] {
    const items: PageItem[] = [];
    if (total <= 0) return items;

    const lastIndex = total - 1;

    if (total <= 7) {
      for (let i = 0; i < total; i++) items.push(i);
      return items;
    }

    items.push(0);

    const start = Math.max(current - 1, 1);
    const end = Math.min(current + 1, lastIndex - 1);

    if (start > 1) items.push('...');

    for (let i = start; i <= end; i++) items.push(i);

    if (end < lastIndex - 1) items.push('...');

    items.push(lastIndex);

    return items;
  }

  private loadProducts(): void {
    this.loading = true;
    this.productService.search({
      category: this.selectedCategoryKey ?? undefined,
      brand: this.selectedBrands.size ? Array.from(this.selectedBrands) : undefined,
      minPrice: this.minPrice,
      maxPrice: this.maxPrice,
      keyword: this.searchKeyword?.trim() || undefined,
      page: this.currentPage,
      size: this.pageSize
    }).subscribe({
      next: response => {
        this.products = response.content;
        this.totalPages = response.totalPages;
        this.loading = false;
      },
      error: () => (this.loading = false)
    });
  }
}