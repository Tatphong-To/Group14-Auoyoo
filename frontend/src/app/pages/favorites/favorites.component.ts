import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterLink } from '@angular/router';
import { BehaviorSubject, Observable, combineLatest } from 'rxjs';
import { map } from 'rxjs/operators';
import { ProductCardComponent } from '../category/product-card/product-card.component';
import { FavoriteService } from '../../services/favorite/favorite.service';
import { AuthService } from '../../services/authen/auth.service';
import { AuthModalService } from '../../services/auth-modal/auth-modal.service';
import { Product } from '../../models/product';

const ALL = 'ทั้งหมด';

@Component({
  selector: 'app-favorites',
  standalone: true,
  imports: [CommonModule, RouterLink, ProductCardComponent],
  templateUrl: './favorites.component.html',
  styleUrl: './favorites.component.css'
})
export class FavoritesComponent implements OnInit {
  readonly all = ALL;
  private readonly selectedTab$ = new BehaviorSubject<string>(ALL);

  isLoggedIn = false;

  /** แท็บหมวดหมู่ = ["ทั้งหมด", ...หมวดที่มีในรายการโปรด] */
  tabs$!: Observable<string[]>;
  /** รายการที่กรองตามแท็บแล้ว (ยังคงลำดับ "ล่าสุดก่อน" จาก backend) */
  visible$!: Observable<Product[]>;
  activeTab$ = this.selectedTab$.asObservable();

  constructor(
    private favoriteService: FavoriteService,
    private auth: AuthService,
    private authModal: AuthModalService
  ) {}

  ngOnInit(): void {
    this.isLoggedIn = this.auth.isLoggedIn();
    this.favoriteService.load(true);

    const favorites$ = this.favoriteService.favorites$;

    this.tabs$ = favorites$.pipe(
      map(list => [ALL, ...Array.from(new Set(list.map(p => p.category))).sort()])
    );

    this.visible$ = combineLatest([favorites$, this.selectedTab$]).pipe(
      map(([list, tab]) => (tab === ALL ? list : list.filter(p => p.category === tab)))
    );
  }

  selectTab(tab: string): void {
    this.selectedTab$.next(tab);
  }

  promptLogin(): void {
    this.authModal.open('login', { reason: 'เข้าสู่ระบบเพื่อดูรายการโปรดของคุณ' });
  }

  trackById(_: number, p: Product): number {
    return p.id;
  }
}
