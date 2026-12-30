import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { KeycloakService } from '../services/keycloak.service';

// No role: any authenticated user. With data.roles: needs one of them.
export const authGuard: CanActivateFn = (route) => {
  const kc = inject(KeycloakService);
  const router = inject(Router);

  if (!kc.isLoggedIn()) return router.parseUrl('/login');

  const roles: string[] = route.data['roles'] ?? [];
  return roles.length === 0 || roles.some((r) => kc.hasRole(r))
    ? true
    : router.parseUrl('/profile');
};