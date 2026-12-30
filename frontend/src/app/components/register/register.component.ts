import { Component, OnInit, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatCardModule } from '@angular/material/card';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { KeycloakService } from '../../services/keycloak.service';
import { ApiService } from '../../services/api.service';

@Component({
  selector: 'app-register',
  standalone: true,
  imports: [
    ReactiveFormsModule, MatCardModule, MatFormFieldModule,
    MatInputModule, MatRadioModule, MatButtonModule, MatProgressBarModule
  ],
  template: `
    <div class="container">
      <mat-progress-bar *ngIf="kc.isLoggedIn()" mode="indeterminate" />
      <mat-card>
        <mat-card-header><mat-card-title>Create your account</mat-card-title></mat-card-header>
        <mat-card-content>
          <p>Registration is handled by Keycloak. Choose your account type first.</p>
          <form [formGroup]="form" (ngSubmit)="register()">
            <mat-radio-group formControlName="role" class="role-group">
              <mat-radio-button value="USER">User</mat-radio-button>
              <mat-radio-button value="EMPLOYER">Employer</mat-radio-button>
            </mat-radio-group>

            <mat-form-field *ngIf="form.value.role === 'EMPLOYER'" class="full">
              <mat-label>Company name</mat-label>
              <input matInput formControlName="companyName" />
            </mat-form-field>

            <button mat-raised-button color="primary" type="submit" [disabled]="form.invalid">
              Register on Keycloak
            </button>
          </form>
        </mat-card-content>
        <mat-card-actions>
          <button mat-button (click)="kc.login()">Already have an account? Sign in</button>
        </mat-card-actions>
      </mat-card>
      @if (error()) { <p class="error">{{ error() }}</p> }
    </div>
  `,
  styles: [`.role-group { display: flex; gap: 16px; margin-bottom: 16px; } .full { width: 100%; } .error { color: #b00020; padding: 0 16px; }`]
})
export class RegisterComponent implements OnInit {
  private fb = inject(FormBuilder);
  private api = inject(ApiService);
  private router = inject(Router);
  kc = inject(KeycloakService);
  error = signal('');

  form = this.fb.nonNullable.group({
    role: ['USER', Validators.required],
    companyName: ['']
  });

  // Keycloak redirects back here after its registration form, so the pending
  // role has to be applied on this page, not on /profile.
  ngOnInit() {
    if (!this.kc.isLoggedIn()) return;
    const pending = this.kc.takePendingRegistration();
    if (pending) {
      this.form.setValue({ role: pending.role, companyName: pending.companyName });
      this.apply(pending.role, pending.companyName);
    } else {
      this.router.navigate(['/profile']);
    }
  }

  register() {
    const { role, companyName } = this.form.getRawValue();
    if (role === 'EMPLOYER' && !companyName.trim()) {
      this.error.set('Company name is required for employers.');
      return;
    }
    this.error.set('');

    // Signed-in users (admin promoting someone) skip the Keycloak hop entirely.
    if (this.kc.isLoggedIn()) this.apply(role, companyName);
    else this.kc.register({ role, companyName });
  }

  private apply(role: string, companyName: string) {
    this.api.completeRegistration(role, companyName).subscribe({
      next: () => this.router.navigate(['/profile']),
      error: () => this.error.set('Could not apply your account type. Contact an administrator.')
    });
  }
}