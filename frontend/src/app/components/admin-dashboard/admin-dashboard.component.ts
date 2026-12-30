import { Component, OnInit, inject, signal, computed } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatButtonModule } from '@angular/material/button';
import { MatSlideToggleModule } from '@angular/material/slide-toggle';
import { MatTableModule } from '@angular/material/table';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { PermissionService } from '../../services/permission.service';
import { ApiService } from '../../services/api.service';

@Component({
  selector: 'app-admin-dashboard',
  standalone: true,
  imports: [
    FormsModule, MatCardModule, MatFormFieldModule, MatInputModule, MatSelectModule,
    MatButtonModule, MatSlideToggleModule, MatTableModule, MatSnackBarModule
  ],
  template: `
    <div class="container">
      <mat-card>
        <mat-card-header><mat-card-title>All users</mat-card-title></mat-card-header>
        <mat-card-content>
          <mat-form-field class="full">
            <mat-label>Search</mat-label>
            <input matInput [ngModel]="query()" (ngModelChange)="query.set($event)" placeholder="name or email" />
          </mat-form-field>

          <table mat-table [dataSource]="filtered()">
            <ng-container matColumnDef="username">
              <th mat-header-cell *matHeaderCellDef>Username</th>
              <td mat-cell *matCellDef="let u">{{ u.username }}</td>
            </ng-container>
            <ng-container matColumnDef="email">
              <th mat-header-cell *matHeaderCellDef>Email</th>
              <td mat-cell *matCellDef="let u">{{ u.email }}</td>
            </ng-container>
            <ng-container matColumnDef="role">
              <th mat-header-cell *matHeaderCellDef>Role</th>
              <td mat-cell *matCellDef="let u">
                <mat-form-field appearance="outline" class="role">
                  <mat-select [ngModel]="roleOf(u)" [disabled]="!perms.has('usermgmt.admin.change-role')" (ngModelChange)="changeRole(u, $event)">
                    <mat-option value="ADMIN">ADMIN</mat-option>
                    <mat-option value="EMPLOYER">EMPLOYER</mat-option>
                    <mat-option value="USER">USER</mat-option>
                  </mat-select>
                </mat-form-field>
              </td>
            </ng-container>
            <ng-container matColumnDef="enabled">
              <th mat-header-cell *matHeaderCellDef>Enabled</th>
              <td mat-cell *matCellDef="let u">
                <mat-slide-toggle [ngModel]="u.enabled" [disabled]="!perms.has('usermgmt.admin.toggle-status')" (ngModelChange)="toggle(u, $event)" />
              </td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="cols"></tr>
            <tr mat-row *matRowDef="let row; columns: cols"></tr>
          </table>
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: [`.full { width: 100%; } .role { width: 140px; }`]
})
export class AdminDashboardComponent implements OnInit {
  private api = inject(ApiService);
  public perms = inject(PermissionService);
  private snack = inject(MatSnackBar);

  cols = ['username', 'email', 'role', 'enabled'];
  users = signal<any[]>([]);
  query = signal('');

  filtered = computed(() => {
    const q = this.query().toLowerCase();
    if (!q) return this.users();
    return this.users().filter((u) =>
      [u.username, u.email, u.firstName, u.lastName]
        .filter(Boolean)
        .some((v: string) => v.toLowerCase().includes(q)));
  });

  ngOnInit() { this.load(); }

  load() {
    this.api.getAllUsers().subscribe({
      next: (u) => this.users.set(u),
      error: () => this.snack.open('Could not load users', 'OK', { duration: 5000 })
    });
  }

  roleOf(u: any): string {
    const roles = u.roles ?? [];
    if (roles.includes('ADMIN')) return 'ADMIN';
    if (roles.includes('EMPLOYER')) return 'EMPLOYER';
    return 'USER';
  }

  // Replace the row and roll back on failure, so the table never shows a state
  // Keycloak rejected.
  private patchRow(id: string, patch: object) {
    this.users.update((rows) => rows.map((u) => (u.id === id ? { ...u, ...patch } : u)));
  }

  toggle(u: any, enabled: boolean) {
    this.patchRow(u.id, { enabled });
    this.api.setUserStatus(u.id, enabled).subscribe({
      error: () => {
        this.patchRow(u.id, { enabled: u.enabled });
        this.snack.open('Failed to update status', 'OK', { duration: 5000 });
      }
    });
  }

  changeRole(u: any, role: string) {
    this.patchRow(u.id, { roles: [role] });
    this.api.setUserRole(u.id, role).subscribe({
      next: () => this.snack.open('Role updated', undefined, { duration: 3000 }),
      error: () => {
        this.patchRow(u.id, { roles: u.roles });
        this.snack.open('Failed to update role', 'OK', { duration: 5000 });
      }
    });
  }
}