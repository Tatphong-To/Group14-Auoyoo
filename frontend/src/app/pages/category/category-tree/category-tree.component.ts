import { Component, EventEmitter, Input, OnChanges, Output, SimpleChanges } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Category } from '../../../models/category';
import { CategoryService } from '../../../services/category/category.service';

export interface BrandToggleEvent {
  brand: string;
  checked: boolean;
}

@Component({
  selector: 'app-category-tree',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './category-tree.component.html',
  styleUrls: ['./category-tree.component.css']
})
export class CategoryTreeComponent implements OnChanges {
  @Input() categories: Category[] = [];
  @Input() selectedCategoryKey: string | null = null;

  @Output() categorySelect = new EventEmitter<string | null>();
  @Output() brandToggle = new EventEmitter<BrandToggleEvent>();

  constructor(private categoryService: CategoryService) {}

  /** หมวดที่เลือก (จาก URL หรือคลิก) อยู่ในกลุ่มที่ยุบอยู่ -> กางกลุ่มแม่ให้เห็นและไฮไลต์ได้ */
  ngOnChanges(changes: SimpleChanges): void {
    if ((changes['selectedCategoryKey'] || changes['categories']) && this.selectedCategoryKey) {
      this.expandAncestors(this.categories, this.selectedCategoryKey);
    }
  }

  /** กางเฉพาะกลุ่มแม่ ไม่กางตัวหมวดเอง (กางหมวด = โหลดรายชื่อแบรนด์) — คืน true ถ้าเจอใน subtree นี้ */
  private expandAncestors(nodes: Category[], key: string): boolean {
    for (const node of nodes) {
      if (node.categoryKey === key) return true;
      if (this.hasChildren(node) && this.expandAncestors(node.children!, key)) {
        node.expanded = true;
        return true;
      }
    }
    return false;
  }

  hasChildren(node: Category): boolean {
    return !!node.children && node.children.length > 0;
  }

  isSelected(node: Category): boolean {
    return !!node.categoryKey && node.categoryKey === this.selectedCategoryKey;
  }

  toggleGroup(node: Category): void {
    node.expanded = !node.expanded;
  }

  // depth 0: กลุ่มหลัก เช่น "อุปกรณ์ทั้งหมด" / "คอมพิวเตอร์เซ็ต"
  // "อุปกรณ์ทั้งหมด" ไม่ผูกกับ category จริงใน DB (categoryKey เป็น null/undefined)
  // คลิกครั้งเดียวต้องทำ 2 อย่าง:
  //   1) toggle expand/collapse ของตัวเอง (^ / v) เหมือนหมวดอื่น
  //   2) reset หมวดย่อย/แบรนด์ที่เปิดหรือติ๊กค้างทั้งต้นไม้ กลับ default
  onRootClick(node: Category): void {
    // ต้องอ่านสถานะ expand เดิมก่อน เพราะ resetTreeViewState() จะ set expanded=false ให้ทุก node
    const willExpand = !node.expanded;
    this.resetTreeViewState(this.categories);
    node.expanded = willExpand;
    this.categorySelect.emit(node.categoryKey ?? null);
  }

  // view-state (expanded / checked / loadingBrands) ถูกเก็บเป็น property บน object ของ node โดยตรง
  // ถ้าไม่ล้างแบบ recursive มันจะค้างอยู่ใต้ subtree ที่ถูกยุบ แล้วโผล่กลับมาเมื่อกางใหม่
  private resetTreeViewState(nodes: Category[]): void {
    for (const n of nodes) {
      n.expanded = false;
      n.checked = false;
      n.loadingBrands = false;
      if (n.children && n.children.length) {
        this.resetTreeViewState(n.children);
      }
    }
  }

  // depth 1: หมวดหมู่จริงที่มี categoryKey ตรงกับ products.category
  onCategoryClick(node: Category): void {
    node.expanded = !node.expanded;

    if (node.expanded && node.categoryKey && !this.hasChildren(node) && !node.loadingBrands) {
      node.loadingBrands = true;
      this.categoryService.getBrands(node.categoryKey).subscribe({
        next: brands => {
          node.children = brands.map(b => ({ name: b.brand, count: b.count, checked: false }));
          node.loadingBrands = false;
        },
        error: () => {
          node.loadingBrands = false;
        }
      });
    }

    if (node.categoryKey) {
      // สำคัญ: emit categoryKey (ค่าอังกฤษ) ไม่ใช่ node.name (ชื่อไทยที่โชว์ใน UI)
      // เพราะ product search API เทียบตรงกับ products.category
      this.categorySelect.emit(node.categoryKey);
    }
  }

  onBrandChange(node: Category): void {
    this.brandToggle.emit({ brand: node.name, checked: !!node.checked });
  }
}