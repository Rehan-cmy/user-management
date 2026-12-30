import { inject } from '@angular/core';
import { CanActivateFn, Router, UrlTree } from '@angular/router';
import { Observable, from, map } from 'rxjs';
import { KeycloakService } from '../services/keycloak.service';
import { PermissionService } from '../services/permission.service';

// Guard that checks the permission named in route.data['permission'] (string or
// string[]) or route.data['permissions'] (string[]). Fail closed: a route using
// this guard must name at least one permission, and an unknown or missing
// permission always denies access. All named keys must be allowed.
export const permissionGuard: CanActivateFn = (route): boolean | UrlTree | Observable<boolean | UrlTree> => {
  const kc = inject(KeycloakService);
  const router = inject(Router);
  const perms = inject(PermissionService);

  if (!kc.isLoggedIn()) {
    return router.parseUrl('/login');
  }

  const permission = route.data['permission'] as string | string[] | undefined;
  const permissions = route.data['permissions'] as string[] | undefined;
  const list: string[] = Array.isArray(permission) ? permission
    : permission ? [permission]
    : (permissions ?? []);

  // A route that uses this guard must name its permissions.
  if (list.length === 0) {
    return router.parseUrl('/profile');
  }

  if (perms.isLoaded()) {
    return list.every((id) => perms.has(id)) ? true : router.parseUrl('/unauthorized');
  }

  return from(perms.load()).pipe(
    map(() => list.every((id) => perms.has(id)) ? true : router.parseUrl('/unauthorized'))
  );
};
