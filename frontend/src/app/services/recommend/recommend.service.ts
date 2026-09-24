import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { Product } from '../../models/product';
import { environment } from '../../../environments/environment';

export interface RecommendationResponse {
  understood: boolean;
  reason: string | null;
  message: string | null;
  narration: string | null;
  products: Product[];
}

@Injectable({ providedIn: 'root' })
export class RecommendService {
  private readonly baseUrl = `${environment.apiUrl}/recommend`;

  constructor(private http: HttpClient) {}

  /** โหมด 1 — ผู้ใช้พิมพ์ความต้องการเอง */
  query(message: string): Observable<RecommendationResponse> {
    return this.http.post<RecommendationResponse>(`${this.baseUrl}/query`, { message });
  }

  /** โหมด 2 — แนะนำอัตโนมัติ ไม่ต้องพิมพ์ */
  getAuto(): Observable<RecommendationResponse> {
    return this.http.get<RecommendationResponse>(`${this.baseUrl}/auto`);
  }
}
