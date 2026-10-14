import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';

import { FavoritesComponent } from './favorites.component';
import { FavoriteService } from '../../services/favorite/favorite.service';
import { AuthService } from '../../services/authen/auth.service';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';
import { Product } from '../../models/product';

// ลิงก์ร้านปลอม — ห้ามใช้ลิงก์ร้านค้าจริงในเทสต์
const product = (id: number, category: string): Product => ({
  id, category, productName: `สินค้า ${id}`, priceMin: 1000, url: `https://shop.example.invalid/p/${id}`, image: '', source: 'JIB'
});

describe('FavoritesComponent', () => {
  let component: FavoritesComponent;
  let fixture: ComponentFixture<FavoritesComponent>;
  let favorites$: BehaviorSubject<Product[]>;
  let favoriteService: jasmine.SpyObj<FavoriteService>;
  let auth: jasmine.SpyObj<AuthService>;
  let authModal: jasmine.SpyObj<AuthModalService>;

  function create(loggedIn: boolean): HTMLElement {
    auth.isLoggedIn.and.returnValue(loggedIn);
    fixture = TestBed.createComponent(FavoritesComponent);
    component = fixture.componentInstance;
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  beforeEach(async () => {
    favorites$ = new BehaviorSubject<Product[]>([]);
    favoriteService = jasmine.createSpyObj<FavoriteService>('FavoriteService',
      ['load', 'isFavorite', 'isFavorite$', 'requiresLogin', 'toggle'], { favorites$: favorites$.asObservable() });
    favoriteService.isFavorite$.and.returnValue(of(true)); // การ์ดในหน้ารายการโปรดเป็นสินค้าที่ชอบอยู่แล้วทั้งหมด
    auth = jasmine.createSpyObj<AuthService>('AuthService', ['isLoggedIn']);
    authModal = jasmine.createSpyObj<AuthModalService>('AuthModalService', ['open']);
    await TestBed.configureTestingModule({
      imports: [FavoritesComponent],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: FavoriteService, useValue: favoriteService },
        { provide: AuthService, useValue: auth },
        { provide: AuthModalService, useValue: authModal }
      ]
    }).compileComponents();
  });

  it('should create', () => {
    create(true);
    expect(component).toBeTruthy();
    expect(favoriteService.load).toHaveBeenCalledWith(true);
  });

  it('ยังไม่ล็อกอิน -> ชวนเข้าสู่ระบบพร้อมเหตุผล', () => {
    const el = create(false);
    expect(el.querySelector('.fav-empty')).not.toBeNull();
    component.promptLogin();
    expect(authModal.open).toHaveBeenCalledWith('login', { reason: 'เข้าสู่ระบบเพื่อดูรายการโปรดของคุณ' });
  });

  it('แท็บหมวด = ทั้งหมด + หมวดที่มีในรายการโปรด และเลือกแท็บแล้วกรองตามหมวด', () => {
    favorites$.next([product(1, 'Notebook'), product(2, 'Mouse'), product(3, 'Notebook')]);
    create(true);
    let tabs: string[] = [];
    let visible: Product[] = [];
    component.tabs$.subscribe(t => (tabs = t));
    component.visible$.subscribe(v => (visible = v));
    expect(tabs).toEqual(['ทั้งหมด', 'Mouse', 'Notebook']);
    expect(visible.length).toBe(3);
    component.selectTab('Notebook');
    expect(visible.map(p => p.id)).toEqual([1, 3]);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelectorAll('app-product-card').length).toBe(2);
  });
});
