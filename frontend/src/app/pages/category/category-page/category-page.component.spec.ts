import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';

import { CategoryPageComponent } from './category-page.component';
import { CategoryService } from '../../../services/category/category.service';
import { ProductService } from '../../../services/product/product.service';
import { Category } from '../../../models/category';
import { HistoryService } from '../../../services/history/history.service';

const TREE: Category[] = [{
  name: 'อุปกรณ์ทั้งหมด', count: 8227, children: [
    { name: 'โน้ตบุ๊ค', categoryKey: 'Notebook', slug: 'notebook', count: 699 },
    { name: 'หูฟัง', categoryKey: 'Headphone', slug: 'headphone', count: 1037 },
    { name: 'ปริ้นเตอร์', categoryKey: 'Printer', slug: 'printer', count: 449 },
    { name: 'อุปกรณ์เสริม', categoryKey: 'Accessories', slug: 'accessories', count: 355 },
    { name: 'คีย์บอร์ด', categoryKey: 'Keyboard', slug: 'keyboard', count: 1638 }
  ]
}];

describe('CategoryPageComponent', () => {
  let harness: RouterTestingHarness;
  let router: Router;
  let history: jasmine.SpyObj<HistoryService>;
  let search: jasmine.Spy;

  beforeEach(async () => {
    history = jasmine.createSpyObj<HistoryService>('HistoryService', ['recordSearch']);
    search = jasmine.createSpy('search').and.returnValue(of({ content: [], totalPages: 0, totalElements: 0, number: 0, size: 9 }));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([
          { path: 'category', component: CategoryPageComponent },
          { path: 'category/:slug', component: CategoryPageComponent }
        ]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: CategoryService, useValue: { getCategoryTree: () => of(structuredClone(TREE)), getBrands: () => of([]) } },
        { provide: ProductService, useValue: { search } },
        { provide: HistoryService, useValue: history }
      ]
    });
    harness = await RouterTestingHarness.create();
    router = TestBed.inject(Router);
  });

  it('should create', async () => {
    expect(await harness.navigateByUrl('/category', CategoryPageComponent)).toBeTruthy();
  });

  // ===== คำค้นใน URL (/category?q=...) — กดค้นหาอีกครั้งจากหน้าประวัติ =====

  it('/category?q=คำค้น -> ค้นคำนั้นทันที', async () => {
    const page = await harness.navigateByUrl(`/category?q=${encodeURIComponent('เมาส์ไร้สาย')}`, CategoryPageComponent);
    expect(page.searchKeyword).toBe('เมาส์ไร้สาย');
    expect(search).toHaveBeenCalledWith(jasmine.objectContaining({ keyword: 'เมาส์ไร้สาย' }));
  });

  it('กดค้นหา -> บันทึกประวัติ และใส่คำค้นใน URL (รีเฟรชแล้วยังอยู่)', async () => {
    const page = await harness.navigateByUrl('/category', CategoryPageComponent);
    page.searchKeyword = '  คีย์บอร์ดบลูทูธ ';
    page.onSearch();
    await harness.fixture.whenStable();
    expect(history.recordSearch).toHaveBeenCalledWith('คีย์บอร์ดบลูทูธ');
    expect(router.url).toBe(`/category?q=${encodeURIComponent('คีย์บอร์ดบลูทูธ')}`);
    expect(search).toHaveBeenCalledWith(jasmine.objectContaining({ keyword: 'คีย์บอร์ดบลูทูธ' }));
  });

  it('ค้นหาจากหน้าหมวด (/category/notebook) -> กลับไปทุกหมวดพร้อมคำค้น', async () => {
    const page = await harness.navigateByUrl('/category/notebook', CategoryPageComponent);
    page.searchKeyword = 'asus';
    page.onSearch();
    await harness.fixture.whenStable();
    harness.detectChanges();
    expect(router.url).toBe('/category?q=asus');
    const next = harness.routeDebugElement!.componentInstance as CategoryPageComponent;
    expect(next.searchKeyword).toBe('asus');
    expect(next.selectedCategoryKey).toBeNull();
  });

  // URL ภาษาไทยจากลิงก์หน้าหลักแบบเก่า -> slug ใหม่
  const legacy: [string, string, string][] = [
    ['โน้ตบุ๊ก', 'notebook', 'Notebook'],
    ['เครื่องเสียง', 'headphone', 'Headphone'],
    ['เครื่องพิมพ์', 'printer', 'Printer'],
    ['อุปกรณ์เสริม', 'accessories', 'Accessories'],
    ['คีย์บอร์ด-เมาส์', 'keyboard', 'Keyboard']
  ];
  for (const [oldSlug, newSlug, key] of legacy) {
    it(`/category/${oldSlug} -> /category/${newSlug}`, async () => {
      await harness.navigateByUrl(`/category/${encodeURIComponent(oldSlug)}`);
      await harness.fixture.whenStable();
      expect(router.url).toBe(`/category/${newSlug}`);
      expect((harness.routeDebugElement!.componentInstance as CategoryPageComponent).selectedCategoryKey).toBe(key);
    });
  }

  it('ชื่อหมวดภาษาไทยใน DB (/category/โน้ตบุ๊ค) ก็พาไป slug ของหมวดนั้น', async () => {
    await harness.navigateByUrl(`/category/${encodeURIComponent('โน้ตบุ๊ค')}`);
    await harness.fixture.whenStable();
    expect(router.url).toBe('/category/notebook');
  });

  it('เปลี่ยน URL แบบ replace -> กดย้อนกลับไม่เด้งกลับมา URL เก่า', async () => {
    const navigate = spyOn(router, 'navigate').and.callThrough();
    await harness.navigateByUrl(`/category/${encodeURIComponent('โน้ตบุ๊ก')}`);
    expect(navigate).toHaveBeenCalledWith(['/category', 'notebook'], { replaceUrl: true });
  });

  it('slug ที่ยังไม่มีหมวด (Power Bank / Tablets) -> คง URL เดิม แสดงทุกหมวด', async () => {
    const page = await harness.navigateByUrl(`/category/${encodeURIComponent('แบตสำรอง')}`, CategoryPageComponent);
    await harness.fixture.whenStable();
    expect(decodeURI(router.url)).toBe('/category/แบตสำรอง');
    expect(page.selectedCategoryKey).toBeNull();
  });
});
