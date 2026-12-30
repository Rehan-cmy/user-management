import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatButtonModule } from '@angular/material/button';
import { MatTableModule } from '@angular/material/table';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { PermissionService } from '../../services/permission.service';
import { ApiService } from '../../services/api.service';

@Component({
  selector: 'app-employer-dashboard',
  standalone: true,
  imports: [FormsModule, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule, MatTableModule, MatSnackBarModule],
  template: `
    <div class="container">
      <mat-card>
        <mat-card-header><mat-card-title>Company profile</mat-card-title></mat-card-header>
        <mat-card-content>
          <mat-form-field class="full"><mat-label>Company name</mat-label>
            <input matInput [(ngModel)]="name" />
          </mat-form-field>
          <mat-form-field class="full"><mat-label>Address</mat-label>
            <input matInput [(ngModel)]="address" />
          </mat-form-field>
        </mat-card-content>
        <mat-card-actions>
          <button mat-raised-button color="primary" [disabled]="!perms.has('usermgmt.employer.save-company')" (click)="save()">Save</button>
        </mat-card-actions>
      </mat-card>

      <mat-card *ngIf="employees().length">
        <mat-card-header><mat-card-title>Employees ({{ employees().length }})</mat-card-title></mat-card-header>
        <mat-card-content>
          <table mat-table [dataSource]="employees()">
            <ng-container matColumnDef="name">
              <th mat-header-cell *matHeaderCellDef>Name</th>
              <td mat-cell *matCellDef="let e">{{ e.firstName }} {{ e.lastName }}</td>
            </ng-container>
            <ng-container matColumnDef="email">
              <th mat-header-cell *matHeaderCellDef>Email</th>
              <td mat-cell *matCellDef="let e">{{ e.email }}</td>
            </ng-container>
            <tr mat-header-row *matHeaderRowDef="cols"></tr>
            <tr mat-row *matRowDef="let row; columns: cols"></tr>
          </table>
        </mat-card-content>
      </mat-card>
    </div>
  `,
  styles: [`.full { width: 100%; } mat-card { margin-bottom: 16px; }`]
})
export class EmployerDashboardComponent implements OnInit {
  private api = inject(ApiService);
  public perms = inject(PermissionService);
  private snack = inject(MatSnackBar);

  cols = ['name', 'email'];
  name = '';
  address = '';
  employees = signal<any[]>([]);

  ngOnInit() { this.load(); }

  private load() {
    this.api.getMyCompany().subscribe({
      next: (c) => {
        this.name = c.name ?? '';
        this.address = c.address ?? '';
        this.employees.set(c.employees ?? []);
      },
      error: () => this.snack.open('No company found yet — save one below.', 'OK', { duration: 5000 })
    });
  }

  save() {
    this.api.saveCompany({ name: this.name, address: this.address }).subscribe({
      next: () => {
        this.snack.open('Saved', undefined, { duration: 3000 });
        this.load();
      },
      error: () => this.snack.open('Save failed', 'OK', { duration: 5000 })
    });
  }
}