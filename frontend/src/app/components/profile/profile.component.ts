import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatButtonModule } from '@angular/material/button';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { PermissionService } from '../../services/permission.service';
import { ApiService } from '../../services/api.service';
import { ProfileSubmenuComponent } from '../profile-submenu/profile-submenu.component';

@Component({
  selector: 'app-profile',
  standalone: true,
  imports: [FormsModule, MatCardModule, MatFormFieldModule, MatInputModule, MatButtonModule, MatSnackBarModule, ProfileSubmenuComponent],
  template: `
    <app-profile-submenu></app-profile-submenu>
    <div class="container">
      <mat-card>
        <mat-card-header><mat-card-title>My profile</mat-card-title></mat-card-header>
        <mat-card-content>
          <p><strong>Email:</strong> {{ profile()?.email }} &nbsp; <strong>Role:</strong> {{ profile()?.role }}</p>
          <mat-form-field class="full"><mat-label>First name</mat-label>
            <input matInput [(ngModel)]="firstName" />
          </mat-form-field>
          <mat-form-field class="full"><mat-label>Last name</mat-label>
            <input matInput [(ngModel)]="lastName" />
          </mat-form-field>
          <mat-form-field class="full"><mat-label>Phone</mat-label>
            <input matInput [(ngModel)]="phone" />
          </mat-form-field>
        </mat-card-content>
        <mat-card-actions>
          <button mat-raised-button color="primary" [disabled]="!perms.has('usermgmt.profile.save')" (click)="save()">Save</button>
        </mat-card-actions>
      </mat-card>
    </div>
  `,
  styles: [`.full { width: 100%; }`]
})
export class ProfileComponent implements OnInit {
  private api = inject(ApiService);
  public perms = inject(PermissionService);
  private snack = inject(MatSnackBar);

  profile = signal<any>(null);
  firstName = '';
  lastName = '';
  phone = '';

  ngOnInit() {
    this.api.getMyProfile().subscribe({
      next: (p) => {
        this.profile.set(p);
        this.firstName = p.firstName;
        this.lastName = p.lastName;
        this.phone = p.phone ?? '';
      },
      error: () => this.snack.open('Could not load profile', 'OK', { duration: 5000 })
    });
  }

  save() {
    this.api.updateMyProfile({ firstName: this.firstName, lastName: this.lastName, phone: this.phone })
      .subscribe({
        next: (p) => {
          this.profile.set(p);
          this.snack.open('Saved', undefined, { duration: 3000 });
        },
        error: () => this.snack.open('Save failed', 'OK', { duration: 5000 })
      });
  }
}