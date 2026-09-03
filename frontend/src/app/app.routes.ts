import { Routes } from '@angular/router';
import { HomeComponent } from './pages/home/home.component';
import { RecommendationsComponent } from './pages/recommendations/recommendations.component';
import { FavoriteComponent } from './pages/favorite/favorite.component';
import { LoginComponent } from './pages/login/login.component';
import { CategoryComponent } from './pages/category/category.component';

export const routes: Routes = [
  { path: '', component: HomeComponent },
  { path: 'category', component: CategoryComponent },
  { path: 'recommendations', component: RecommendationsComponent },
  { path: 'favorites', component: FavoriteComponent },
  { path: 'login', component: LoginComponent },
  { path: 'category/:slug', component: CategoryComponent },
];