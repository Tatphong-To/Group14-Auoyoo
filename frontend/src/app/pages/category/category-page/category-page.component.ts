import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { CategoryTreeComponent } from '../category-tree/category-tree.component';
import { ProductCardComponent } from '../product-card/product-card.component';
import { PriceRange, PriceRangeComponent } from '../price-range/price-range.component';
import { CategoryService } from '../../../services/category/category.service';
import { ProductService } from '../../../services/product/product.service';
import { Category } from '../../../models/category';
import { Product } from '../../../models/product';

export type PageItem = number | '...';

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

  constructor(
    private categoryService: CategoryService,
    private productService: ProductService
  ) {}

  ngOnInit(): void {
    this.categoryService.getCategoryTree().subscribe(tree => (this.categories = tree));
    this.loadProducts();
  }

  // ค้นหาด้วยคำ: ล้าง filter หมวดหมู่/แบรนด์เดิมทิ้ง ไม่ให้ค้างซ้อนกับคำค้นหา
  onSearch(): void {
    this.selectedCategoryKey = null;
    this.selectedBrands.clear();
    this.currentPage = 0;
    this.loadProducts();
  }

  onCategorySelect(categoryKey: string | null): void {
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