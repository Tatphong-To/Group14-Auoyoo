import { Routes } from '@angular/router';
import { HomeComponent } from './pages/home/home.component';
import { RecommendationsComponent } from './pages/recommendations/recommendations.component';
import { FavoritesComponent } from './pages/favorites/favorites.component';
import { AuthRedirectComponent } from './pages/auth-redirect/auth-redirect.component';
import { CategoryPageComponent } from './pages/category/category-page/category-page.component';
import { ProductDetailComponent } from './pages/product-detail/product-detail.component';
import { ProfileComponent } from './pages/profile/profile.component';
import { HistoryComponent } from './pages/history/history.component';
import { authGuard } from './guards/auth.guard';

export const routes: Routes = [
  { path: '', component: HomeComponent },
  { path: 'category', component: CategoryPageComponent },
  { path: 'recommendations', component: RecommendationsComponent },
  { path: 'favorites', component: FavoritesComponent },
  { path: 'profile', component: ProfileComponent, canActivate: [authGuard] },
  { path: 'history', component: HistoryComponent, canActivate: [authGuard] },
  // /login, /register: deep link เข้าตรง ๆ -> เปิด auth-modal-host ที่หน้าแรกแทน (ดู AuthRedirectComponent)
  { path: 'login', component: AuthRedirectComponent, data: { authView: 'login' } },
  { path: 'register', component: AuthRedirectComponent, data: { authView: 'register' } },
  // ลิงก์รีเซ็ตจากอีเมลแบบเก่า (/reset-password?token=...) เลิกใช้แล้ว — เปิด popup ลืมรหัสผ่าน (รหัส 6 หลัก) แทน
  { path: 'reset-password', component: AuthRedirectComponent, data: { authView: 'forgot' } },
  { path: 'category/:slug', component: CategoryPageComponent },
  { path: 'products/:id', component: ProductDetailComponent },
];
