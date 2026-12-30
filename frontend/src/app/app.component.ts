import { Component, OnInit, inject } from '@angular/core';
import { NgIf } from '@angular/common';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatToolbarModule } from '@angular/material/toolbar';
import { KeycloakService } from './services/keycloak.service';
import { PermissionService } from './services/permission.service';
import { AppLauncherComponent } from './components/app-launcher/app-launcher.component';

@Component({
  selector: 'app-root',
  standalone: true,
  imports: [RouterOutlet, RouterLink, RouterLinkActive, MatToolbarModule, MatButtonModule, NgIf, AppLauncherComponent],
  template: `
    <mat-toolbar color="primary" *ngIf="kc.isLoggedIn()">
      <span>User Management</span>
      <span class="spacer"></span>
      <app-launcher />
      <a mat-button routerLink="/profile" routerLinkActive="active" *ngIf="perms.has('usermgmt.profile')">Profile</a>
      <a mat-button routerLink="/employer" routerLinkActive="active" *ngIf="perms.has('usermgmt.employer') && perms.has('app.employer-portal')">Employer</a>
      <a mat-button routerLink="/admin" routerLinkActive="active" *ngIf="perms.has('usermgmt.admin')">Admin</a>
      <a mat-button routerLink="/admin/access" routerLinkActive="active" *ngIf="perms.has('usermgmt.admin')">Access</a>
      <a mat-button routerLink="/dashboard" routerLinkActive="active" *ngIf="perms.has('usermgmt.dashboard') && perms.has('app.cache-dashboard')">Dashboard</a>
      <button mat-button (click)="logout()">Logout</button>
    </mat-toolbar>
    <router-outlet />
  `,
  styles: [`.active { text-decoration: underline; }`]
})
export class AppComponent implements OnInit {
  kc = inject(KeycloakService);
  perms = inject(PermissionService);

  ngOnInit(): void {
    if (this.kc.isLoggedIn()) {
      this.perms.load();
    }
  }

  logout(): void {
    this.perms.clear();
    this.kc.logout();
  }
}
