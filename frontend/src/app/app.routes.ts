import { Routes } from '@angular/router';
import { authGuard } from './core/auth.guard';
import { permissionGuard } from './core/permission.guard';

export const routes: Routes = [
  { path: '', redirectTo: 'profile', pathMatch: 'full' },
  {
    path: 'login',
    loadComponent: () => import('./components/login/login.component').then((m) => m.LoginComponent)
  },
  {
    path: 'register',
    loadComponent: () => import('./components/register/register.component').then((m) => m.RegisterComponent)
  },
  {
    path: 'unauthorized',
    loadComponent: () => import('./components/unauthorized/unauthorized.component').then((m) => m.UnauthorizedComponent)
  },
  {
    path: 'profile',
    canActivate: [authGuard, permissionGuard],
    data: { permission: 'usermgmt.profile' },
    loadComponent: () => import('./components/profile/profile.component').then((m) => m.ProfileComponent)
  },
  {
    path: 'profile/security',
    canActivate: [authGuard, permissionGuard],
    data: { permission: 'usermgmt.profile.security', title: 'Security', profileMenu: true },
    loadComponent: () => import('./components/section-placeholder/section-placeholder.component').then((m) => m.SectionPlaceholderComponent)
  },
  {
    path: 'profile/activity',
    canActivate: [authGuard, permissionGuard],
    data: { permission: 'usermgmt.profile.activity', title: 'Activity', profileMenu: true },
    loadComponent: () => import('./components/section-placeholder/section-placeholder.component').then((m) => m.SectionPlaceholderComponent)
  },
  {
    path: 'profile/reports',
    canActivate: [authGuard, permissionGuard],
    data: { permission: 'usermgmt.profile.reports', title: 'Reports', profileMenu: true },
    loadComponent: () => import('./components/section-placeholder/section-placeholder.component').then((m) => m.SectionPlaceholderComponent)
  },
  {
    path: 'help',
    canActivate: [authGuard, permissionGuard],
    data: { permission: ['app.help-desk'], title: 'Help Desk', profileMenu: false },
    loadComponent: () => import('./components/section-placeholder/section-placeholder.component').then((m) => m.SectionPlaceholderComponent)
  },
  {
    path: 'employer',
    canActivate: [authGuard, permissionGuard],
    data: { roles: ['EMPLOYER', 'ADMIN'], permission: ['usermgmt.employer', 'app.employer-portal'] },
    loadComponent: () => import('./components/employer-dashboard/employer-dashboard.component').then((m) => m.EmployerDashboardComponent)
  },
  {
    path: 'admin',
    canActivate: [authGuard, permissionGuard],
    data: { roles: ['ADMIN'], permission: 'usermgmt.admin' },
    loadComponent: () => import('./components/admin-dashboard/admin-dashboard.component').then((m) => m.AdminDashboardComponent)
  },
  {
    path: 'admin/access',
    canActivate: [authGuard, permissionGuard],
    data: { roles: ['ADMIN'], permission: ['usermgmt.admin'] },
    loadComponent: () => import('./components/access-matrix/access-matrix.component').then((m) => m.AccessMatrixComponent)
  },
  {
    path: 'dashboard',
    canActivate: [authGuard, permissionGuard],
    data: { roles: ['ADMIN'], permission: ['usermgmt.dashboard', 'app.cache-dashboard'] },
    loadComponent: () => import('./components/dashboard/dashboard.component').then((m) => m.DashboardComponent)
  },
  { path: '**', redirectTo: 'profile' }
];
