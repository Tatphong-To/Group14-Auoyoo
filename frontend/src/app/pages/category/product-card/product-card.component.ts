import { Component, Input, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ThaiDatePipe } from '../../../pipes/thai-date.pipe';
import { ProductImageDirective } from '../../../components/product-image/product-image.directive';
import { Router } from '@angular/router';
import { Observable, combineLatest } from 'rxjs';
import { map } from 'rxjs/operators';
import { Product } from '../../../models/product';
import { CompareService } from '../../../services/compare/compare.service';
import { FavoriteService } from '../../../services/favorite/favorite.service';
import { AuthModalService } from '../../../services/auth-modal/auth-modal.service';

@Component({
  selector: 'app-product-card',
  standalone: true,
  imports: [CommonModule, ProductImageDirective, ThaiDatePipe],
  templateUrl: './product-card.component.html',
  styleUrls: ['./product-card.component.css']
})
export class ProductCardComponent implements OnInit {
  @Input({ required: true }) product!: Product;

  isFavorite$!: Observable<boolean>;
  isInCompare$!: Observable<boolean>;
  /** ปิดปุ่มเปรียบเทียบเมื่อ list เต็มและสินค้านี้ยังไม่อยู่ใน list */
  compareDisabled$!: Observable<boolean>;

  constructor(
    private compareService: CompareService,
    private favoriteService: FavoriteService,
    private authModal: AuthModalService,
    private router: Router
  ) {}

  ngOnInit(): void {
    this.isFavorite$ = this.favoriteService.isFavorite$(this.product.id);
    this.isInCompare$ = this.compareService.isInCompare$(this.product.id);
    this.compareDisabled$ = combineLatest([
      this.compareService.isFull$(),
      this.isInCompare$
    ]).pipe(map(([full, inList]) => full && !inList));
  }

  onToggleFavorite(): void {
    // ยังไม่ล็อกอิน -> เด้ง login modal แทนการเก็บลง localStorage
    if (this.favoriteService.requiresLogin()) {
      this.authModal.open('login', { reason: 'เข้าสู่ระบบเพื่อบันทึกรายการโปรด' });
      return;
    }
    this.favoriteService.toggle(this.product).subscribe({ error: () => {} });
  }

  onToggleCompare(): void {
    this.compareService.toggle(this.product);
  }

  onViewDetails(): void {
    this.router.navigate(['/products', this.product.id]);
  }
}
