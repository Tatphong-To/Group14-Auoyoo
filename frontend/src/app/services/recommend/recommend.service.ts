import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, timeout } from 'rxjs';
import { Product } from '../../models/product';
import { environment } from '../../../environments/environment';

export interface RecommendationResponse {
  understood: boolean;
  reason: string | null;
  message: string | null;
  narration: string | null;
  products: Product[];
}

/** ความยาวข้อความสูงสุด — ต้องตรงกับ app.recommend.max-message-length ฝั่ง backend */
export const AI_MAX_MESSAGE_LENGTH = 300;

// backend รอคิว LLM ได้ถึง llm.queue-wait-ms (30 วิ) แล้วเรียก LLM ได้ถึง llm.timeout-ms (120 วิ) = แย่สุด 150 วิ
// เผื่อไว้อีก 30 วิ กันหน้าแชทตัดทิ้งก่อน backend ตอบ และกันค้าง loading ถ้า response ไม่กลับมาเลย
const AI_REQUEST_TIMEOUT_MS = 180_000;

@Injectable({ providedIn: 'root' })
export class RecommendService {
  private readonly baseUrl = `${environment.apiUrl}/recommend`;

  constructor(private http: HttpClient) {}

  /** โหมด 1 — ผู้ใช้พิมพ์ความต้องการเอง */
  query(message: string): Observable<RecommendationResponse> {
    return this.http.post<RecommendationResponse>(`${this.baseUrl}/query`, { message })
      .pipe(timeout(AI_REQUEST_TIMEOUT_MS));
  }

  /** โหมด 2 — แนะนำอัตโนมัติ ไม่ต้องพิมพ์ */
  getAuto(): Observable<RecommendationResponse> {
    return this.http.get<RecommendationResponse>(`${this.baseUrl}/auto`)
      .pipe(timeout(AI_REQUEST_TIMEOUT_MS));
  }
}
