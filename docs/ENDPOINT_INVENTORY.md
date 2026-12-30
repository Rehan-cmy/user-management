# Endpoint Inventory

Generated from every Spring controller under
`backend/src/main/java/com/example/usermanagement`.

Base path for each controller comes from the class-level `@RequestMapping`.
Extra checks are in-method guards (e.g. isAdmin(jwt), ownership, validation) that run in addition to the Spring Security rule.

| HTTP method | Path | Controller class | PreAuthorize rule | RequirePermission id | Extra checks inside the method | Notes |
|---|---|---|---|---|---|---|
| GET | /api/admin/users | AdminController | hasRole('ADMIN') (class) | api.admin.users.list | none | Transactional read-only |
| PUT | /api/admin/users/{id}/status | AdminController | hasRole('ADMIN') (class) | api.admin.users.status | none | |
| PUT | /api/admin/users/{id}/role | AdminController | hasRole('ADMIN') (class) | api.admin.users.role | role validation (ADMIN, EMPLOYER, USER) | |
| GET | /api/admin/access-matrix | PermissionAdminController | hasRole('ADMIN') (class) | api.admin.access.read | none | Transactional read-only |
| PUT | /api/admin/access-matrix | PermissionAdminController | hasRole('ADMIN') (class) | api.admin.access.update | role/key validation | Transactional |
| GET | /api/company | CompanyController | hasAnyRole('EMPLOYER', 'ADMIN') | api.company.read | isAdmin(jwt); null/missing profile; no company for non-admin | Returns full Company entity |
| GET | /api/company/all | CompanyController | hasRole('ADMIN') | api.company.all.list | none | |
| GET | /api/company/{id} | CompanyController | hasAnyRole('EMPLOYER', 'ADMIN') | api.company.read-by-id | isAdmin(jwt); ownership check (user's company id must match) | |
| PUT | /api/company | CompanyController | hasAnyRole('EMPLOYER', 'ADMIN') | api.company.update | isAdmin(jwt); company name validation | Returns Company (large response) |
| GET | /api/dashboard/product/{id} | DashboardController | hasRole('ADMIN') (class) | api.dashboard.product | none | Sleeps 1 s, records timing |
| GET | /api/dashboard/stats | DashboardController | hasRole('ADMIN') (class) | api.dashboard.stats | none | Cache dashboard counters |
| GET | /api/dashboard/users-summary | DashboardController | hasRole('ADMIN') (class) | api.dashboard.users-summary | none | |
| GET | /api/dashboard/redis-info | DashboardController | hasRole('ADMIN') (class) | api.dashboard.redis-info | none | |
| DELETE | /api/dashboard/cache | DashboardController | hasRole('ADMIN') (class) | api.dashboard.cache-clear | none | Clears the products cache |
| GET | /api/users/me | UserController | hasAnyRole('USER', 'EMPLOYER', 'ADMIN') (class) | api.users.me.read | none | Creates profile row if missing |
| PUT | /api/users/me | UserController | hasAnyRole('USER', 'EMPLOYER', 'ADMIN') (class) | api.users.me.update | none | |
| POST | /api/users/me/registration | UserController | hasAnyRole('USER', 'EMPLOYER', 'ADMIN') (class) | none | none | ADMIN rejected inside UserService |
| GET | /api/permissions/me | PermissionController | none | none | try/catch returns 403 on exception | Returns effective permissions |

## Summary

- 18 endpoints across 6 controllers.
- 16 endpoints carry RequirePermission (all except /api/permissions/me and /api/users/me/registration).
- 1 endpoint has no PreAuthorize at all: /api/permissions/me (relies on authenticated() from SecurityConfig).
- Several endpoints have in-method checks beyond the Spring Security rule (see the "Extra checks" column).
- CompanyController has the most in-method logic: isAdmin(jwt) guards, ownership checks, and null handling.

## Known issues

- /api/company and /api/company/{id} return the full Company entity, which serialises the employees list. After the @JsonIgnore fix the list is excluded, but the response still contains all company fields. (unverified)
- /api/admin/users calls Keycloak's Admin API with the service account. If that account lacks view-users / query-users, the call returns 403. (unverified)
- /api/dashboard/stats and /api/admin/users have both PreAuthorize and RequirePermission. Both must pass.
