import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of } from 'rxjs';

import { CategoryTreeComponent } from './category-tree.component';
import { CategoryService } from '../../../services/category/category.service';
import { Category } from '../../../models/category';

function tree(): Category[] {
  return [
    { name: 'อุปกรณ์ทั้งหมด', count: 8227, children: [
      { name: 'โน้ตบุ๊ค', categoryKey: 'Notebook', slug: 'notebook', count: 699 },
      { name: 'เมาส์', categoryKey: 'Mouse', slug: 'mouse', count: 1012 }
    ] },
    { name: 'คอมพิวเตอร์เซ็ต', count: 159, children: [
      { name: 'คอมพิวเตอร์เซ็ต', categoryKey: 'Computer Set,Computer / PC', slug: 'computer-set', count: 159 }
    ] }
  ];
}

describe('CategoryTreeComponent', () => {
  let component: CategoryTreeComponent;
  let fixture: ComponentFixture<CategoryTreeComponent>;
  let el: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [CategoryTreeComponent],
      providers: [{ provide: CategoryService, useValue: { getBrands: () => of([]) } }]
    })
    .compileComponents();

    fixture = TestBed.createComponent(CategoryTreeComponent);
    component = fixture.componentInstance;
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('หมวดที่เลือกอยู่ในกลุ่มที่ยุบ -> กางกลุ่มแม่ และไฮไลต์หมวดนั้น', () => {
    fixture.componentRef.setInput('categories', tree());
    fixture.componentRef.setInput('selectedCategoryKey', 'Notebook');
    fixture.detectChanges();

    const active = el.querySelectorAll('.category-row.sub.active');
    expect(active.length).toBe(1);
    expect(active[0].textContent).toContain('โน้ตบุ๊ค');
    expect(active[0].getAttribute('aria-current')).toBe('page');
    expect(component.categories[0].expanded).toBeTrue();   // กลุ่มแม่กาง
    expect(component.categories[1].expanded).toBeFalsy();  // กลุ่มอื่นไม่ยุ่ง
    expect(component.categories[0].children![0].expanded).toBeFalsy(); // ไม่กางตัวหมวด (ไม่โหลดแบรนด์เอง)
  });

  it('รายการหมวดมาทีหลัง selection (รอโหลดจาก backend) ก็ยังกางให้', () => {
    fixture.componentRef.setInput('selectedCategoryKey', 'Computer Set,Computer / PC');
    fixture.detectChanges();
    fixture.componentRef.setInput('categories', tree());
    fixture.detectChanges();

    expect(component.categories[1].expanded).toBeTrue();
    expect(el.querySelector('.category-row.sub.active')?.textContent).toContain('คอมพิวเตอร์เซ็ต');
  });

  it('ไม่ได้เลือกหมวด -> ไม่กางอะไรเอง', () => {
    fixture.componentRef.setInput('categories', tree());
    fixture.detectChanges();
    expect(component.categories.every(n => !n.expanded)).toBeTrue();
  });
});
