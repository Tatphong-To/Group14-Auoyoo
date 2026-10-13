import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';

import { ProductCardComponent } from './product-card.component';
import { Product } from '../../../models/product';

const mockProduct: Product = {
  id: 1,
  category: 'Notebook',
  productName: 'Test Notebook',
  url: 'https://example.com/p/1',
  priceMin: 19990
};

describe('ProductCardComponent', () => {
  let component: ProductCardComponent;
  let fixture: ComponentFixture<ProductCardComponent>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ProductCardComponent],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])]
    })
    .compileComponents();

    fixture = TestBed.createComponent(ProductCardComponent);
    component = fixture.componentInstance;
    component.product = mockProduct;
    fixture.detectChanges();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('แสดง "ราคา ณ วันที่" เป็นวันที่ไทยจากข้อมูลสินค้า', () => {
    component.product = { ...mockProduct, priceAsOf: '2026-08-20' };
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.price-date')?.textContent?.trim()).toBe('ราคา ณ วันที่ 20 ส.ค. 2569');
  });

  it('ไม่มีวันที่ราคา -> ไม่แสดงบรรทัดวันที่', () => {
    expect(fixture.nativeElement.querySelector('.price-date')).toBeNull();
  });
});
