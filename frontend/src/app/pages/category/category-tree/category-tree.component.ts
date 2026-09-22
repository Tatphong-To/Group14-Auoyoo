import { Component, EventEmitter, Input, Output } from '@angular/core';
import { CommonModule } from '@angular/common';
import { Category } from '../../../models/category';
import { FormsModule } from '@angular/forms';

@Component({
  selector: 'app-category-tree',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './category-tree.component.html',
  styleUrls: ['./category-tree.component.css']
})
export class CategoryTreeComponent {
  @Input() categories: Category[] = [];
  @Input() selectedNames: Set<string> = new Set();
  @Output() toggle = new EventEmitter<string>();

  isSelected(name: string): boolean {
    return this.selectedNames.has(name);
  }

  hasChildren(node: Category): boolean {
    return !!node.children && node.children.length > 0;
  }

  toggleExpand(node: Category): void {
    node.expanded = !node.expanded;
  }

  onToggle(name: string): void {
    this.toggle.emit(name);
  }

  onLeafToggle(node: Category): void {
    // ส่งชื่อแบรนด์ที่ถูกติ๊ก/ยกเลิกติ๊กออกไป
    this.toggle.emit(node.name);
  }
}
