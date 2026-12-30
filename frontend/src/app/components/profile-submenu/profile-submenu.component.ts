import { Component, inject } from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { PermissionService } from '../../services/permission.service';

@Component({
  selector: 'app-profile-submenu',
  standalone: true,
  imports: [RouterLink, RouterLinkActive],
  template: `
    <nav class="profile-submenu">
      @if (perms.has('usermgmt.profile.overview')) {
        <a routerLink="/profile" routerLinkActive="active" [routerLinkActiveOptions]="{ exact: true }">Overview</a>
      }
      @if (perms.has('usermgmt.profile.security')) {
        <a routerLink="/profile/security" routerLinkActive="active">Security</a>
      }
      @if (perms.has('usermgmt.profile.activity')) {
        <a routerLink="/profile/activity" routerLinkActive="active">Activity</a>
      }
      @if (perms.has('usermgmt.profile.reports')) {
        <a routerLink="/profile/reports" routerLinkActive="active">Reports</a>
      }
    </nav>
  `,
  styles: [`
    .profile-submenu {
      display: flex;
      gap: 8px;
      padding: 8px 0 16px;
      border-bottom: 1px solid var(--border);
      margin-bottom: 16px;
    }
    .profile-submenu a {
      padding: 6px 12px;
      border-radius: 8px;
      color: var(--text);
      text-decoration: none;
      opacity: 0.7;
    }
    .profile-submenu a.active {
      background: var(--glass);
      opacity: 1;
      font-weight: 600;
    }
  `]
})
export class ProfileSubmenuComponent {
  public perms = inject(PermissionService);
}
