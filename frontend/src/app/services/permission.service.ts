import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

const URL = 'http://localhost:8090/api/permissions/me';

export interface MyPermissions {
  userId: string;
  roles: string[];
  permissions: string[];
}

@Injectable({ providedIn: 'root' })
export class PermissionService {
  private readonly http = inject(HttpClient);

  private readonly permissions = signal<Set<string>>(new Set());
  private readonly loaded = signal<boolean>(false);
  private loadPromise: Promise<void> | null = null;

  load(): Promise<void> {
    if (this.loadPromise) return this.loadPromise;
    this.loadPromise = firstValueFrom(this.http.get<MyPermissions>(URL))
      .then((result) => {
        this.permissions.set(new Set(result?.permissions ?? []));
        this.loaded.set(true);
      })
      .catch(() => {
        this.permissions.set(new Set());
        this.loaded.set(true);
        console.warn('Permission load failed; hiding all permission-gated UI.');
      });
    return this.loadPromise;
  }

  has(id: string): boolean {
    return this.permissions().has(id);
  }

  hasAny(ids: string[]): boolean {
    return ids.some((id) => this.permissions().has(id));
  }

  clear(): void {
    this.permissions.set(new Set());
    this.loaded.set(false);
    this.loadPromise = null;
  }

  isLoaded(): boolean {
    return this.loaded();
  }
}
