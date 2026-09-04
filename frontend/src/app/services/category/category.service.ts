import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { map, Observable } from 'rxjs';
import { Category } from '../../models/category';
import { environment } from '../../../environments/environment';

@Injectable({ providedIn: 'root' })
export class CategoryService {
  private readonly baseUrl = `${environment.apiUrl}/categories`;

  constructor(private http: HttpClient) {}

  getCategoryTree(): Observable<Category[]> {
    return this.http
      .get<{ category: string; count: number }[]>(this.baseUrl)
      .pipe(map(categories => categories.map((item, index) => ({
        id: index + 1,
        name: item.category,
        count: item.count,
        parentId: null,
        children: []
      }))));
  }
}
