import { Routes } from '@angular/router';
import { HomeComponent } from './pages/home/home.component';
import { RecommendationsComponent } from './pages/recommendations/recommendations.component';
import { FavoritesComponent } from './pages/favorites/favorites.component';
import { LoginComponent } from './pages/login/login.component';
import { CategoryPageComponent } from './pages/category/category-page/category-page.component';
import { ProductDetailComponent } from './pages/product-detail/product-detail.component';

export const routes: Routes = [
  { path: '', component: HomeComponent },
  { path: 'category', component: CategoryPageComponent },
  { path: 'recommendations', component: RecommendationsComponent },
  { path: 'favorites', component: FavoritesComponent },
  { path: 'login', component: LoginComponent },
  { path: 'category/:slug', component: CategoryPageComponent },
  { path: 'products/:id', component: ProductDetailComponent },
];
