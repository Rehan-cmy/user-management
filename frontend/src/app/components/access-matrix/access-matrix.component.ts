import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { PermissionService } from '../../services/permission.service';
import { ApiService } from '../../services/api.service';
import { APPS } from '../../core/app-registry';

interface Row {
  key: string;
  type: string;
  parentKey: string | null;
  description: string;
  roles: { EMPLOYER: string; USER: string };
}

interface Group {
  title: string;
  rows: Row[];
}

@Component({
  selector: 'app-access-matrix',
  standalone: true,
  imports: [FormsModule, MatCardModule, MatButtonModule, MatCheckboxModule, MatSnackBarModule],
  template: `
    <div class="container">
      @for (g of groups; track g.title) {
        <mat-card>
          <mat-card-header><mat-card-title>{{ g.title }}</mat-card-title></mat-card-header>
          <mat-card-content>
            <table class="access-table">
              <thead>
                <tr><th>Item</th><th>Admin</th><th>Employer</th><th>User</th></tr>
              </thead>
              <tbody>
                @for (row of g.rows; track row.key) {
                  <tr>
                    <td>{{ label(row) }}</td>
                    <td><mat-checkbox [checked]="true" [disabled]="true"></mat-checkbox></td>
                    <td><mat-checkbox [(ngModel)]="values[row.key].EMPLOYER"></mat-checkbox></td>
                    <td><mat-checkbox [(ngModel)]="values[row.key].USER"></mat-checkbox></td>
                  </tr>
                }
              </tbody>
            </table>
          </mat-card-content>
        </mat-card>
      }
      <div class="actions">
        <button mat-raised-button color="primary" [disabled]="!hasChanges()" (click)="save()">Save changes</button>
      </div>
    </div>
  `,
  styles: [`
    .access-table { width: 100%; border-collapse: collapse; }
    .access-table th, .access-table td { padding: 8px 4px; text-align: left; }
    .actions { margin-top: 16px; }
  `]
})
export class AccessMatrixComponent implements OnInit {
  private api = inject(ApiService);
  public perms = inject(PermissionService);
  private snack = inject(MatSnackBar);

  groups: Group[] = [];
  values: Record<string, { EMPLOYER: boolean; USER: boolean }> = {};
  private initial: Record<string, { EMPLOYER: boolean; USER: boolean }> = {};

  ngOnInit() { this.load(); }

  load() {
    this.api.getAccessMatrix().subscribe({
      next: (rows: any[]) => {
        const matrix = rows as Row[];
        this.groups = this.buildGroups(matrix);
        this.values = {};
        this.initial = {};
        for (const r of matrix) {
          const v = {
            EMPLOYER: r.roles?.EMPLOYER === 'ALLOW',
            USER: r.roles?.USER === 'ALLOW'
          };
          this.values[r.key] = { ...v };
          this.initial[r.key] = { ...v };
        }
      },
      error: (e) => this.snack.open('Could not load access matrix: ' + (e?.status ?? ''), 'OK', { duration: 5000 })
    });
  }

  buildGroups(matrix: Row[]): Group[] {
    const groups: Group[] = [];
    const apps = matrix.filter((r) => r.type === 'APPLICATION');
    if (apps.length) groups.push({ title: 'Applications', rows: apps });

    const submenus = matrix.filter((r) => r.type === 'SUBMENU');
    const byParent = new Map<string, Row[]>();
    for (const r of submenus) {
      const p = r.parentKey ?? '';
      if (!byParent.has(p)) byParent.set(p, []);
      byParent.get(p)!.push(r);
    }
    for (const [parent, rows] of byParent) {
      groups.push({ title: `Submenus of ${this.parentLabel(parent)}`, rows });
    }
    return groups;
  }

  parentLabel(parent: string): string {
    const app = APPS.find((a) => a.key === parent);
    return app ? app.label : parent;
  }

  label(row: Row): string {
    const app = APPS.find((a) => a.key === row.key);
    return app ? app.label : (row.description ?? row.key);
  }

  hasChanges(): boolean {
    for (const key of Object.keys(this.values)) {
      if (this.values[key].EMPLOYER !== this.initial[key]?.EMPLOYER) return true;
      if (this.values[key].USER !== this.initial[key]?.USER) return true;
    }
    return false;
  }

  save() {
    const changes: { key: string; role: string; allowed: boolean }[] = [];
    for (const key of Object.keys(this.values)) {
      if (this.values[key].EMPLOYER !== this.initial[key]?.EMPLOYER) {
        changes.push({ key, role: 'EMPLOYER', allowed: this.values[key].EMPLOYER });
      }
      if (this.values[key].USER !== this.initial[key]?.USER) {
        changes.push({ key, role: 'USER', allowed: this.values[key].USER });
      }
    }
    if (!changes.length) return;
    this.api.updateAccessMatrix(changes).subscribe({
      next: () => {
        this.snack.open('Saved. Users see changes after their next page reload.', undefined, { duration: 5000 });
        this.load();
      },
      error: (e) => this.snack.open('Save failed: ' + (e?.status ?? ''), 'OK', { duration: 5000 })
    });
  }
}
