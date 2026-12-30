import { Component, inject, signal } from '@angular/core';
import { NgIf, NgFor } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { MatIconModule } from '@angular/material/icon';
import { MatButtonModule } from '@angular/material/button';
import { PermissionService } from '../../services/permission.service';
import { APPS } from '../../core/app-registry';

@Component({
  selector: 'app-launcher',
  standalone: true,
  imports: [NgIf, NgFor, FormsModule, RouterLink, MatIconModule, MatButtonModule],
  template: `
    <button mat-icon-button (click)="toggle()" aria-label="Apps">
      <mat-icon>apps</mat-icon>
    </button>
    <div class="panel" *ngIf="open">
      <input [(ngModel)]="query" placeholder="Search apps..." />
      <div class="grid">
        <a *ngFor="let app of filtered" [routerLink]="app.route" (click)="close()" class="tile">
          <mat-icon>{{ app.icon }}</mat-icon>
          <span>{{ app.label }}</span>
        </a>
      </div>
    </div>
  `,
  styles: [`
    .panel {
      position: absolute;
      top: 100%;
      right: 0;
      background: rgba(20, 20, 30, 0.95);
      border: 1px solid rgba(255, 255, 255, 0.1);
      border-radius: 8px;
      padding: 12px;
      z-index: 1000;
      min-width: 240px;
    }
    .grid {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 8px;
      margin-top: 8px;
    }
    .tile {
      display: flex;
      flex-direction: column;
      align-items: center;
      padding: 8px;
      text-decoration: none;
      color: inherit;
      border-radius: 4px;
    }
    .tile:hover { background: rgba(255, 255, 255, 0.1); }
    input { width: 100%; padding: 4px 8px; box-sizing: border-box; }
  `]
})
export class AppLauncherComponent {
  private readonly perms = inject(PermissionService);
  open = false;
  query = '';

  get filtered() {
    const q = this.query.toLowerCase();
    return APPS.filter((a) => a.label.toLowerCase().includes(q) && this.perms.has(a.key));
  }

  toggle(): void { this.open = !this.open; }
  close(): void { this.open = false; }
}
