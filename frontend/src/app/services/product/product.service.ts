import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { PageResponse, Product } from '../../models/product';
import { environment } from '../../../environments/environment';

export interface ProductFilter {
  category?: string;
  brand?: string;
  minPrice?: number;
  maxPrice?: number;
  page?: number;
  size?: number;
}

@Injectable({ providedIn: 'root' })
export class ProductService {
  private readonly baseUrl = `${environment.apiUrl}/products`;

  constructor(private http: HttpClient) {}

  search(filter: ProductFilter): Observable<PageResponse<Product>> {
    let params = new HttpParams()
      .set('page', (filter.page ?? 0).toString())
      .set('size', (filter.size ?? 9).toString());

    if (filter.category) {
      params = params.set('category', filter.category);
    }
    if (filter.brand) {
      params = params.set('brand', filter.brand);
    }
    if (filter.minPrice != null) {
      params = params.set('minPrice', filter.minPrice.toString());
    }
    if (filter.maxPrice != null) {
      params = params.set('maxPrice', filter.maxPrice.toString());
    }

    return this.http.get<PageResponse<Product>>(this.baseUrl, { params });
  }
}
