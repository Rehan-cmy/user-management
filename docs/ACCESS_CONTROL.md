# Access Control

## 1. Overview

Access control is centralized, role-based plus user-level, enforced in two places:

- **Angular (display only)**: menus, routes, buttons and links are shown or hidden based on the permission set loaded from the backend. This is for user experience only.
- **Spring Boot (security)**: every protected API is checked by a single interceptor before the controller method runs. The backend makes the final decision.

Identity comes only from the validated Keycloak JWT (`sub` and `realm_access.roles`). The UI never sends permission ids or roles to the backend.

## 2. Concepts

Permission types (from `PermissionType`):

- `APPLICATION` (for example `app.employer-portal`)
- `MENU` / `SUBMENU` (for example `usermgmt.profile.security`)
- `PAGE` (for example `usermgmt.admin`)
- `ACTION` (for example `usermgmt.admin.change-role`)
- `API` (for example `api.admin.users.list`)

A permission may have a `parentKey`. A child is effective only if all of its parents are effective.

Two levels of grant:

- **Role level** (`role_permission`): effects for a role (`ADMIN`, `EMPLOYER`, `USER`).
- **User level** (`user_permission`): effects for one Keycloak user (`keycloak_user_id` = JWT `sub`).

Rules (see section 5): multiple roles are additive (union), an explicit `DENY` always wins, and `user_grant_required` means a user-level `ALLOW` is also required.

## 3. Permission key naming conventions

Keys are lowercase, dot-separated, stable and **never renamed**. Deprecate and add a new key instead. Examples taken from `PermissionSeeder`:

- UI: `usermgmt`, `usermgmt.profile`, `usermgmt.profile.overview`, `usermgmt.admin.change-role`
- API: `api.users.me.read`, `api.admin.users.list`, `api.dashboard.cache-clear`
- Application: `app.employer-portal`, `app.cache-dashboard`, `app.help-desk`

Every API key is used by exactly one annotated endpoint. The startup check (`PermissionStartupCheck`) fails if the same key is used by more than one endpoint and logs a warning if a key is not an active permission.

## 4. Database tables

Columns are taken from the JPA entities.

### permission

- `permission_key` (PK)
- `type` (`APPLICATION`, `MENU`, `SUBMENU`, `PAGE`, `ACTION`, `API`)
- `parent_key`
- `description`
- `user_grant_required` (boolean)
- `active` (boolean)

### role_permission

- `id`
- `role_name`
- `permission_key`
- `effect` (`ALLOW` or `DENY`)
- unique on (`role_name`, `permission_key`)

### user_permission

- `id`
- `keycloak_user_id` (the JWT `sub`)
- `permission_key`
- `effect` (`ALLOW` or `DENY`)
- unique on (`keycloak_user_id`, `permission_key`)

### permission_audit

- `id`
- `changed_by`
- `target` (`role:<role>` or a user id)
- `permission_key`
- `old_effect`
- `new_effect`
- `changed_at`

Seed data is created by `PermissionSeeder` at backend startup. It only adds rows that do not already exist, so every environment starts the same.

## 5. Effective-access rules

Applied in this exact order by `PermissionEvaluator.effectivePermissions`:

1. Identity comes only from the validated JWT: user id (`sub`) and realm roles (`realm_access.roles`).
2. Unknown or inactive permission: denied.
3. Role level: collect effects from all of the user's roles. Any `DENY` means denied. Otherwise at least one `ALLOW` is required.
4. User level: a user `DENY` means denied.
5. If `user_grant_required` is `true`, a user `ALLOW` is also required. Otherwise a user `ALLOW` is not needed.
6. Parent check: every parent in the chain must also be in the locally granted set, otherwise denied.
7. Nothing configured means denied.

## 6. Backend

### Protecting an API

Add `@RequirePermission` next to the existing `@PreAuthorize`:

```java
@GetMapping("/stats")
@RequirePermission("api.dashboard.stats")
public StatsService.Stats stats() {
    return stats.snapshot();
}
```

### How the interceptor works

`PermissionWebMvcConfig` registers `PermissionInterceptor` for `/api/**`. For each request:

1. If the handler is not a `HandlerMethod`, allow.
2. Read `@RequirePermission` from the method, then from the bean type. If none, allow (unannotated APIs are untouched).
3. Read the JWT from the security context. If there is no JWT, return **401**.
4. Extract `sub` and `realm_access.roles`.
5. Call `CachedPermissionService.isAllowed(sub, roles, key)`. If false, return **403**.
6. Any exception during evaluation returns **403** (fail closed).

`PermissionStartupCheck` runs at startup and throws `IllegalStateException` on a duplicate permission key. It logs an error (but does not stop startup) if an annotated key is not an active permission.

### 401 and 403

- **401**: missing, invalid or expired token (Spring Security resource server, or the interceptor when no JWT is present).
- **403**: authenticated but not permitted. A short generic message is returned, never tokens or internal details.

### Endpoints that are NOT annotated

- `GET /api/permissions/me`: open to any authenticated user so Angular can load the permission set.
- `POST /api/users/me/registration`: intentionally not annotated with `@RequirePermission`. It runs right after sign-up, when a new user has only the default USER role. It is protected by the class-level role rule, the user id taken from the JWT, an exact USER or EMPLOYER role check, and a once-only rule (registrationCompleted flag; returns 409 on a repeat).

### Full list of annotated endpoints

| Method | Path | Permission key |
|---|---|---|
| GET | /api/dashboard/product/{id} | api.dashboard.product |
| GET | /api/dashboard/stats | api.dashboard.stats |
| GET | /api/dashboard/users-summary | api.dashboard.users-summary |
| GET | /api/dashboard/redis-info | api.dashboard.redis-info |
| DELETE | /api/dashboard/cache | api.dashboard.cache-clear |
| GET | /api/admin/users | api.admin.users.list |
| PUT | /api/admin/users/{id}/status | api.admin.users.status |
| PUT | /api/admin/users/{id}/role | api.admin.users.role |
| GET | /api/admin/access-matrix | api.admin.access.read |
| PUT | /api/admin/access-matrix | api.admin.access.update |
| GET | /api/company | api.company.read |
| GET | /api/company/all | api.company.all.list |
| GET | /api/company/{id} | api.company.read-by-id |
| PUT | /api/company | api.company.update |
| GET | /api/users/me | api.users.me.read |
| PUT | /api/users/me | api.users.me.update |

## 7. Caching

`CachedPermissionService` (used by the interceptor):

- Redis key: `perm:user:<sub>:<roles hash>`, where the roles hash is the first 4 bytes (8 hex chars) of SHA-256 over the sorted, uppercased roles joined by comma.
- Value: the effective permission set as JSON.
- TTL: `permission.cache.ttl-seconds`, default 60 seconds.

Flow: read from Redis; on miss compute via `PermissionEvaluator` and store. `evictUser(sub)` scans and deletes `perm:user:<sub>:*`. `evictAll()` scans and deletes `perm:user:*`. `PermissionAdminController` calls `evictAll()` after every save.

`CachedPermissionProvider` caches user-permission rows separately under `perm:user:<sub>` (TTL 60 s) with `evict(sub)`.

Fallback:

- If Redis is down, `CachedPermissionService` catches the exception and computes from the database.
- If the database is also unavailable, evaluation throws and the interceptor returns 403 (fail closed).

Revocation delay:

- User-permission changes take effect within the TTL (up to 60 s) unless evicted.
- Role changes made in Keycloak take effect when the user's token refreshes, because roles form part of the cache key hash.
- Changes made through the admin API evict all effective-permission keys immediately.

## 8. Angular integration

- `PermissionService` (`src/app/services/permission.service.ts`): after login calls `GET /api/permissions/me` once, stores the set in a signal, exposes `has(id)` and `hasAny(ids)`. `clear()` on logout. `load()` is cached via a promise.
- `permissionGuard` (`src/app/core/permission.guard.ts`): reads `route.data['permission']` (string or array) or `route.data['permissions']`. All named keys must pass. Not logged in redirects to `/login`; denied redirects to `/unauthorized`. Loads permissions if not yet loaded.
- `HasPermissionDirective` (`src/app/core/has-permission.directive.ts`): structural directive `*appHasPermission`, renders only when `hasAny` is true. Fail closed on empty list, unknown id or not-yet-loaded permissions.
- App launcher (`src/app/components/app-launcher/app-launcher.component.ts`): filters `APPS` by `perms.has(app.key)`.
- Profile submenu (`src/app/components/profile-submenu/profile-submenu.component.ts`): each link shown only when `perms.has(its key)`.
- Access matrix page (`src/app/components/access-matrix/access-matrix.component.ts`): admin UI for role permissions.
- The auth interceptor (`src/app/core/auth.interceptor.ts`) refreshes the token, attaches the Bearer token, and calls `login()` only for a 401 response, at most once per page load. Other errors (403, 400, 500, network) are passed to the page, which shows its own message.
- UI hiding is never security: the backend always decides.

## 9. Configuration for administrators

### Access page

Route `/admin/access` (link "Access" next to "Admin", shown when `perms.has('usermgmt.admin')`). It shows:

- one card "Applications" for `APPLICATION` rows;
- one card per parent key for `SUBMENU` rows, titled "Submenus of <parent label>".

Columns: Item, Admin (checked, disabled), Employer, User. A checkbox is checked when the stored value is `ALLOW`. "Save changes" sends only the changed cells as `[{key, role, allowed}]`, then reloads the matrix and shows "Saved. Users see changes after their next page reload." The button is disabled when nothing changed. The Admin column cannot be changed.

Changes are stored as `ALLOW`/`DENY` rows in `role_permission`.

### Personal (user-level) permission via SQL

There is no UI for this yet. Example:

```sql
-- grant
INSERT INTO user_permission (keycloak_user_id, permission_key, effect)
VALUES ('<jwt-sub>', 'usermgmt.admin.change-role', 'ALLOW')
ON CONFLICT (keycloak_user_id, permission_key) DO UPDATE SET effect = 'ALLOW';

-- deny
INSERT INTO user_permission (keycloak_user_id, permission_key, effect)
VALUES ('<jwt-sub>', 'usermgmt.admin.change-role', 'DENY')
ON CONFLICT (keycloak_user_id, permission_key) DO UPDATE SET effect = 'DENY';

-- revoke
DELETE FROM user_permission
WHERE keycloak_user_id = '<jwt-sub>'
  AND permission_key = 'usermgmt.admin.change-role';
```

A DENY always wins over an ALLOW. Remove the row to return to the role default.

A change takes effect within the cache TTL (up to 60 s) unless the user-permission cache is evicted.

### Enable / disable a user

From the Admin page: `PUT /api/admin/users/{id}/status` toggles the Keycloak `enabled` flag. Permissions are not deleted. A disabled user's current token stays valid until it expires (about 5 minutes); the user cannot sign in again.

## 10. Keycloak setup

- Realm: `user-management` (`keycloak/realm-export.json`).
- Realm roles: `ADMIN`, `EMPLOYER`, `USER`. `defaultRoles` is `["USER"]`, so every new user starts as `USER`.
- Clients:
  - `springboot-backend` (confidential, service account enabled, client secret configured in `application.yml` (not shown here)).
  - `angular-frontend` (public, standard flow, redirect URIs `http://localhost:4200/*`).
- Test users in the export: `admin@test.com`, `employer@test.com`, `user@test.com` (password `ChangeMe123!`, temporary).
- Service account (`service-account-springboot-backend`) needs realm-management roles `view-users`, `query-users` and `manage-users`. `manage-users` is required for enabling or disabling users and changing roles; without it Keycloak returns 403. The export file does not contain `manage-users` yet, so it must be assigned by hand in Clients, springboot-backend, Service accounts roles, until the export is updated.

Import the export by starting Keycloak with `--import-realm` and the file in the import folder, or via Realm settings, Action, Partial import in the admin console. Client secrets and placeholder passwords must be changed in every non-local environment.
The export does not contain the springboot-backend client secret. After importing the realm, open the Keycloak admin console, Clients, springboot-backend, Credentials, copy the generated client secret and set it in the backend's application.yml. Never commit the secret.

## 11. Logging

- `PermissionInterceptor` logs a `WARN` on denial: `userId`, `permissionKey`, request path.
- `PermissionInterceptor` logs an `ERROR` if evaluation throws.
- `PermissionSeeder` logs permission and role row counts at startup.
- Tokens, passwords and secrets are never logged.

## 12. Troubleshooting

| Symptom | Likely cause | Check | Fix |
|---|---|---|---|
| Blank page after code change | Stale Angular build cache | `.angular` folder | Clear `.angular` and rebuild |
| 401 after about 5 minutes | Access token expired | Browser network tab | Re-login; interceptor calls `login()` once for a 401 |
| 403 on the admin user list | Missing Keycloak service account roles | Keycloak service account roles | Grant `view-users` and `query-users` (and `manage-users` if needed) |
| "Unknown permission key" at startup | Annotated key not in `permission` table | Startup log | Add the permission to `PermissionSeeder` or fix the annotation |
| "Duplicate permission key" at startup | Same key used by two endpoints | Startup exception | Use a unique key per endpoint |
| Port 8090 or 4200 already in use | Another process | `netstat` / task manager | Stop the other process or change the port |
| Cache not refreshing | Redis TTL not expired | Wait or inspect Redis | Wait up to 60 s, or clear Redis keys `perm:user:*` |
| Backend fails to start with NoUniqueBeanDefinitionException in keycloak mode ("more than one 'primary' bean") | Before the fix, CachedPermissionProvider was @Primary and created in both modes, next to the @Primary KeycloakTokenPermissionProvider | Startup log names cachedPermissionProvider and keycloakTokenPermissionProvider | Fixed: CachedPermissionProvider is only created when permission.source is database (or missing). If it still happens, check the PERMISSION_SOURCE spelling and that no other PermissionProvider is @Primary |

## 13. Known limitations

- Personal (user-level) permission management has no UI; it is done with SQL (section 9).
- Role changes made in Keycloak apply at the next token refresh, not immediately.
- A disabled user keeps a valid token until it expires.
- The company API permission keys are not linked to the app switch for the Employer Portal (unverified).
- The Admin column in the access matrix is locked to checked.
- `CachedPermissionProvider` caches user-permission rows for up to 60 s; manual SQL changes can take that long to reflect.
- Angular automated tests and integration tests are not implemented.
- A new user may choose USER or EMPLOYER at registration by design, without approval.
- The Access page (access matrix) writes `role_permission` and `permission_audit` in PostgreSQL. The user status and role endpoints (`/api/admin/users/{id}/status` and `/role`) write to Keycloak; the role endpoint also updates the local profile. In Keycloak mode, a role-level change made on the Access page does not reach Keycloak tokens until the sync script is run, or the same change is made in the Keycloak console. This stays true until the write side is built.
- In Keycloak mode a change reaches a user at the next token refresh or the next sign-in. The access-token lifetime is Unverified: `keycloak/realm-export.json` has no lifespan setting, and the server value was not checked. The Keycloak default is commonly 5 minutes.
- The Redis cache is skipped in Keycloak mode. Effective permission sets and user rule rows are not cached, so the database is read on each request.
## 14. Test status

Backend (JUnit/Mockito), 54 tests, all passing:

- `AdminControllerTest`
- `PermissionAdminControllerTest`
- `CachedPermissionProviderTest`
- `CachedPermissionServiceTest`
- `PermissionEvaluatorTest`
- `PermissionInterceptorTest`
- `KeycloakAdminServiceSummaryTest`
- `RedisInfoServiceTest`
- `UserServiceTest`

Angular automated tests: Not implemented.
Integration tests: Not implemented.

## 15. Permission source: database or Keycloak

### Setting the mode

The property is `permission.source`. It defaults to `database`. Spring reads the environment variable `PERMISSION_SOURCE` for it, so set the variable in the shell that starts the backend. The value is case-sensitive: use lowercase.

Database mode (default; the variable can also be left unset):

```
set PERMISSION_SOURCE=database
java -jar backend\target\user-management-0.0.1-SNAPSHOT.jar
```

Keycloak mode:

```
set PERMISSION_SOURCE=keycloak
java -jar backend\target\user-management-0.0.1-SNAPSHOT.jar
```

`set` affects only that command window. Unverified: whether `Run_Backend.cmd` passes the variable through; check the script before relying on it.

### Which provider answers

| Mode | Provider that answers | Where the catalog comes from | Caching |
|---|---|---|---|
| `database` | `CachedPermissionProvider` (primary), wrapping `LocalPermissionProvider` | `role_permission` and `user_permission` in PostgreSQL | Redis: user rows (`perm:user:<sub>`) and effective sets, 60 s |
| `keycloak` | `KeycloakTokenPermissionProvider` (primary) | Catalog (`permission` table: type, parent, `user_grant_required`, active) from PostgreSQL through `LocalPermissionProvider`. Role and user rules from the JWT | None. `CachedPermissionProvider` is not created, and `CachedPermissionService` skips Redis |

The evaluation rules in section 5 are the same in both modes. Only the source of the role and user rules changes.

`KeycloakTokenPermissionProvider` reads the rules from `resource_access.access-catalog.roles` in the JWT. A role named `perm:<key>` is a role-level ALLOW, `deny:<key>` is a DENY, and `grant:<key>` is a user-level ALLOW. A `deny:` role gives a role-level DENY, or a user-level DENY when the user holds it directly.

### Keycloak role naming in the client `access-catalog`

| Role | Meaning | Where it is attached |
|---|---|---|
| `perm:<key>` | Role-level allow | Composite of the realm role `ADMIN`, `EMPLOYER` or `USER`, for each `role_permission` ALLOW row |
| `deny:<key>` | Deny. Wins over every allow | Composite of the realm role for each DENY row in `role_permission`. Assigned directly to a user for a DENY row in `user_permission` |
| `grant:<key>` | Personal grant for one user | Assigned directly to that user for each ALLOW row in `user_permission`. Only matters when the permission has `user_grant_required` |

The catalog structure still comes from PostgreSQL: `type`, `parent_key`, `user_grant_required` and `active` are read from the `permission` table in both modes. Keycloak holds only the grant roles listed above.

Prerequisites (Unverified in this environment):

- The client `access-catalog` is not in `keycloak/realm-export.json`. It must exist in the running realm before the sync script runs.
- The JWT must contain `resource_access.access-catalog.roles` for a user. This depends on client scope and mapper settings on the Keycloak server, which are not checked here.

### Sync script: `keycloak\Sync-AccessCatalog.ps1`

What it does:

1. Reads, read-only, through `docker exec um_postgres psql`: active permission keys, `role_permission` rows for `ADMIN`, `EMPLOYER` and `USER`, and `user_permission` rows. Only `SELECT` is allowed.
2. Creates any missing client roles `perm:`, `deny:` and `grant:` in `access-catalog`.
3. Adds the `perm:` and `deny:` roles as composites of the realm roles.
4. Assigns `grant:` and `deny:` roles directly to users. A user ID that does not exist in Keycloak is skipped.

Usage:

```
cd keycloak
.\Sync-AccessCatalog.ps1          # dry run: prints what would change, changes nothing
.\Sync-AccessCatalog.ps1 -Apply   # makes the changes
```

- Dry run is the default. Nothing is created, added or assigned without `-Apply`.
- Safe to repeat by design: roles that exist are skipped, existing composites and assignments are skipped, and an HTTP 409 on create is counted as skipped. Unverified: the second-run counts have not been confirmed against a live Keycloak.
- It does not delete anything. A row removed from PostgreSQL leaves its Keycloak role, composite or assignment in place.
- It needs a Keycloak master-realm admin username and password. The script prompts for them and does not print or save them. Use a master admin account, not a user-realm account.
- It calls the Keycloak admin REST API on `http://localhost:8080`, realm `user-management`, client `access-catalog`.
- The catalog file is `keycloak-catalog\access-catalog.json`, outside the `keycloak` folder. Never put a .json file that is not a Keycloak realm into the `keycloak` folder, because Keycloak imports every .json there at startup.

## Files

Backend:

- `src/main/java/com/example/usermanagement/permission/Permission.java`
- `src/main/java/com/example/usermanagement/permission/PermissionType.java`
- `src/main/java/com/example/usermanagement/permission/Effect.java`
- `src/main/java/com/example/usermanagement/permission/RolePermission.java`
- `src/main/java/com/example/usermanagement/permission/UserPermission.java`
- `src/main/java/com/example/usermanagement/permission/PermissionAudit.java`
- `src/main/java/com/example/usermanagement/permission/PermissionRepository.java`
- `src/main/java/com/example/usermanagement/permission/RolePermissionRepository.java`
- `src/main/java/com/example/usermanagement/permission/UserPermissionRepository.java`
- `src/main/java/com/example/usermanagement/permission/PermissionAuditRepository.java`
- `src/main/java/com/example/usermanagement/permission/PermissionProvider.java`
- `src/main/java/com/example/usermanagement/permission/LocalPermissionProvider.java`
- `src/main/java/com/example/usermanagement/permission/CachedPermissionProvider.java`
- `src/main/java/com/example/usermanagement/permission/PermissionEvaluator.java`
- `src/main/java/com/example/usermanagement/permission/CachedPermissionService.java`
- `src/main/java/com/example/usermanagement/permission/PermissionInterceptor.java`
- `src/main/java/com/example/usermanagement/permission/PermissionWebMvcConfig.java`
- `src/main/java/com/example/usermanagement/permission/RequirePermission.java`
- `src/main/java/com/example/usermanagement/permission/PermissionStartupCheck.java`
- `src/main/java/com/example/usermanagement/permission/PermissionSeeder.java`
- `src/main/java/com/example/usermanagement/permission/PermissionController.java`
- `src/main/java/com/example/usermanagement/controller/PermissionAdminController.java`
- `src/main/java/com/example/usermanagement/controller/AdminController.java`
- `src/main/java/com/example/usermanagement/controller/DashboardController.java`
- `src/main/java/com/example/usermanagement/controller/CompanyController.java`
- `src/main/java/com/example/usermanagement/controller/UserController.java`

Angular:

- `src/app/services/permission.service.ts`
- `src/app/core/permission.guard.ts`
- `src/app/core/has-permission.directive.ts`
- `src/app/core/auth.interceptor.ts`
- `src/app/components/app-launcher/app-launcher.component.ts`
- `src/app/components/profile-submenu/profile-submenu.component.ts`
- `src/app/components/access-matrix/access-matrix.component.ts`
- `src/app/app.component.ts`
- `src/app/app.routes.ts`
