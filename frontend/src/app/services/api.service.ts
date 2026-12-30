import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

const API = 'http://localhost:8090/api';

export interface UserProfile {
  id: number;
  keycloakId: string;
  email: string;
  firstName: string;
  lastName: string;
  phone: string | null;
  role: string;
  company?: Company | null;
}

export interface Company {
  id: number;
  name: string;
  address: string | null;
  employees?: UserProfile[];
}

@Injectable({ providedIn: 'root' })
export class ApiService {
  private http = inject(HttpClient);

  getMyProfile(): Observable<UserProfile> {
    return this.http.get<UserProfile>(`${API}/users/me`);
  }

  updateMyProfile(profile: Partial<UserProfile>): Observable<UserProfile> {
    return this.http.put<UserProfile>(`${API}/users/me`, profile);
  }

  completeRegistration(role: string, companyName: string): Observable<UserProfile> {
    return this.http.post<UserProfile>(`${API}/users/me/registration`, { role, companyName });
  }

  getMyCompany(): Observable<Company> {
    return this.http.get<Company>(`${API}/company`);
  }

  saveCompany(company: Partial<Company>): Observable<Company> {
    return this.http.put<Company>(`${API}/company`, company);
  }

  // Search is filtered client-side in the admin table, so no server param is sent.
  getAllUsers(): Observable<any[]> {
    return this.http.get<any[]>(`${API}/admin/users`);
  }

  setUserStatus(id: string, enabled: boolean): Observable<void> {
    return this.http.put<void>(`${API}/admin/users/${id}/status`, null, { params: { enabled } });
  }

  setUserRole(id: string, role: string): Observable<void> {
    return this.http.put<void>(`${API}/admin/users/${id}/role`, null, { params: { role } });
  }

  getAccessMatrix(): Observable<any[]> {
    return this.http.get<any[]>(`${API}/admin/access-matrix`);
  }

  updateAccessMatrix(changes: { key: string; role: string; allowed: boolean }[]): Observable<any[]> {
    return this.http.put<any[]>(`${API}/admin/access-matrix`, changes);
  }
}