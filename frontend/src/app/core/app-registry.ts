export interface AppModule {
  key: string;
  label: string;
  icon: string;
  route: string;
}

export const APPS: AppModule[] = [
  { key: 'usermgmt', label: 'User Management', icon: 'manage_accounts', route: '/profile' },
  { key: 'app.employer-portal', label: 'Employer Portal', icon: 'business', route: '/employer' },
  { key: 'app.cache-dashboard', label: 'Cache Dashboard', icon: 'speed', route: '/dashboard' },
  { key: 'app.help-desk', label: 'Help Desk', icon: 'support_agent', route: '/help' }
];
