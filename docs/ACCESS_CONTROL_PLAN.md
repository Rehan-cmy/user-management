# Access Control Plan: Centralized Role-Based and User-Level Permissions

## 1. Goal
Build one access-control mechanism, based on Keycloak roles plus user-level permissions, that is enforced in two places: the Angular UI (menus, routes, buttons) and the Spring Boot backend (APIs). The backend always makes the final decision. The UI only hides or disables things.

## 2. Current project (starting point)
- Frontend: Angular 17 (standalone components, Angular Material), http://localhost:4200
- Backend: Java 17, Spring Boot 3, Spring Security (JWT resource server), http://localhost:8090
- Identity: Keycloak realm "user-management", realm roles ADMIN, EMPLOYER, USER
- Data: PostgreSQL (profiles, companies), Redis (cache)
- Pages: /login, /register, /profile, /employer, /admin, /dashboard
- Existing endpoints use method-level @PreAuthorize (hasRole / hasAnyRole) on the controllers. SecurityConfig only requires authentication.

## 3. Decisions (to confirm with the team lead)
| ID | Decision | Default chosen |
|----|----------|----------------|
| D1 | Where permissions are stored | PostgreSQL tables behind a PermissionProvider interface. Keycloak holds identity and roles only. |
| D2 | Authentication Service | In this project the Spring Boot backend plays that role. A second implementation can later call the real service over HTTP. |
| D3 | Multiple roles | Additive (union of all grants). |
| D4 | Explicit deny | A deny at role level or user level always wins over any allow. |
| D5 | User-level allow | It cannot create access that the roles do not give. It is only an extra requirement when the permission is flagged user_grant_required. |
| D6 | Failure of the permission check | Fail closed: deny the request and log it. |
| D7 | Permission change delay | At most 60 seconds (cache TTL), or immediately when changed through the admin API (cache eviction). Role changes made in Keycloak take effect when the user's token refreshes (up to the access token lifespan). |
| D8 | Unannotated APIs | Behave exactly as today (existing authentication and existing rules only). |

## 4. Permission model
### 4.1 Resource types
APPLICATION, MENU, SUBMENU, PAGE, ACTION, API. Each permission may have a parent. A child is effective only if all its parents are effective.

### 4.2 Permission key convention
- Lowercase, dot-separated, stable. Never rename a key; deprecate it and add a new one.
- UI: <app>.<menu>[.<submenu>].<page-or-action>   example: usermgmt.admin.change-role
- API: api.<module>.<resource>.<verb>   example: api.admin.users.list
- Every API key must be used by exactly one annotated endpoint.

### 4.3 Tables (PostgreSQL)
| Table | Columns |
|-------|---------|
| permission | permission_key (PK), type, parent_key, description, user_grant_required (boolean), active (boolean) |
| role_permission | role_name, permission_key, effect (ALLOW or DENY). Unique on (role_name, permission_key) |
| user_permission | keycloak_user_id (the JWT "sub"), permission_key, effect (ALLOW or DENY). Unique on (keycloak_user_id, permission_key) |
| permission_audit | id, changed_by, target (role or user), permission_key, old_effect, new_effect, changed_at |
Seed data is created by an idempotent Java seeder (PermissionSeeder) that runs at backend startup. It only adds rows that do not exist, so every environment starts the same.

### 4.4 Keycloak seed (configuration as code)
`keycloak\realm-export.json` holds the realm, roles, clients, service-account roles and test users. It never contains real secrets or passwords. How to apply it: start Keycloak with the file imported (`--import-realm` with the file in the import folder), or use Realm settings, Action, Partial import in the admin console. Client secrets and the placeholder passwords must be changed in every environment other than local development.

## 5. Effective access rules (in this order)
1. Identity comes only from the validated JWT: user id (sub) and realm roles (realm_access.roles). Request headers carrying user ids, roles or permissions are ignored.
2. If the permission is unknown or inactive, deny.
3. Role level: collect effects from all of the user's roles. Any DENY means denied. Otherwise at least one ALLOW is required.
4. User level: a user DENY means denied.
5. If user_grant_required is true, a user ALLOW is also required. Otherwise a user ALLOW is not needed.
6. Parent check: every parent in the chain must also be effective, otherwise denied.
7. Nothing configured means denied for protected permissions.

## 6. Backend design (Spring Boot)
- Annotation: @RequirePermission("api.admin.users.list") on controller methods (or classes).
- One central enforcement component (a HandlerInterceptor or an AOP aspect). No permission logic inside controllers.
- PermissionProvider interface with LocalPermissionProvider (database now) and RemotePermissionProvider (HTTP client with a short timeout, later).
- PermissionEvaluator applies section 5 and returns allow or deny.
- Errors: no token, invalid token or expired token gives 401 (Spring Security resource server). Authenticated but not permitted gives 403. A short generic message is returned, never tokens or internal details.
- Annotated APIs are checked before the method runs. Unannotated APIs are not touched.
- New endpoints:
  - GET /api/permissions/me returns the effective permission keys of the current user (used by Angular).
  - Admin endpoints to read the catalog and to change role permissions and user permissions. Each is itself protected with @RequirePermission.
- Logging: log user id, permission key and decision for denials. Never log tokens or passwords.

## 7. Caching
- Redis key: `perm:user:<sub>:<roles hash>`, value is the permission set as JSON, TTL 60 seconds.
- Role changes take effect when the user's token refreshes (since roles form part of the cache key hash). A user-permission change takes effect within the TTL (60 s) or immediately after an eviction.
- Evict the user key when a user permission changes. Evict all affected users (or all keys) when a role permission changes.
- If Redis is down, evaluate from the database. If the database is also unavailable, deny (fail closed).
- Document the maximum delay for revocation (D7).

## 8. Frontend design (Angular)
- PermissionService: after login call GET /api/permissions/me once, keep the set in memory, expose has(key). Clear it on logout and reload it after a token refresh.
- permissionGuard (CanActivateFn): reads a permission key from route data. If not allowed, redirect to /unauthorized.
- Structural directive *appHasPermission="'key'" with a mode: hide (default) or disable.
- Menu: build the toolbar from a menu configuration (application, menu, submenu, page, permission key) and show only what is permitted. Parents hide their children.
- Pages /unauthorized and a clear message for 403 responses. A 401 response sends the user to log in again, at most once per page load.
- The existing auth interceptor already attaches the bearer token. No permission ids or roles are added to requests.
- UI checks are for user experience only. The backend decides.

## 9. Build phases (one at a time, test after each)
| Phase | Work | Check |
|-------|------|-------|
| 0 | Backup and branch. Write this plan. | File exists. |
| 1 | Tables, migration and seed data (section 10). | Tables and rows exist. |
| 2 | PermissionProvider, PermissionEvaluator, GET /api/permissions/me. | Endpoint returns keys for admin, employer, user. |
| 3 | @RequirePermission and central enforcement, 401 and 403 handling. Protect 2 endpoints first. Note: In Phase 3 @RequirePermission is added next to the existing @PreAuthorize and both must pass. In-method checks such as isAdmin(jwt) in CompanyController stay. | 403 for wrong user, 401 without token, unannotated APIs unchanged. |
| 4 | Redis cache, eviction, fail-closed behavior. | Revocation works within the TTL, Redis or DB down gives deny. |
| 5 | Angular PermissionService, guard, directive, menu from permissions, /unauthorized. | Hidden links, blocked direct URLs, disabled buttons. |
| 6 | Migrate remaining endpoints one controller at a time, then retire old hasRole rules only after tests pass. Note: @PreAuthorize is removed only in Phase 6, after tests pass. In-method checks such as isAdmin(jwt) in CompanyController stay. | Same behavior as before. |
| 7 | Admin screens: role permission matrix and user overrides. | Changes apply and are audited. |
| 8 | Automated tests (section 12). | All green. |
| 9 | Documentation (section 13). | Reviewed. |

## 10. Permission catalog for the current app (initial seed)
### UI permissions
| Key | Type | Parent | Admin | Employer | User |
|-----|------|--------|-------|----------|------|
| app.employer-portal | APPLICATION | none | allow | allow | no |
| app.cache-dashboard | APPLICATION | none | allow | no | no |
| app.help-desk | APPLICATION | none | allow | allow | allow |
| usermgmt | APPLICATION | none | allow | allow | allow |
| usermgmt.profile | PAGE | usermgmt | allow | allow | allow |
| usermgmt.profile.overview | SUBMENU | usermgmt.profile | allow | allow | allow |
| usermgmt.profile.security | SUBMENU | usermgmt.profile | allow | allow | allow |
| usermgmt.profile.activity | SUBMENU | usermgmt.profile | allow | allow | no |
| usermgmt.profile.reports | SUBMENU | usermgmt.profile | allow | no | no |
| usermgmt.profile.save | ACTION | usermgmt.profile | allow | allow | allow |
| usermgmt.employer | PAGE | usermgmt | allow | allow | no |
| usermgmt.employer.save-company | ACTION | usermgmt.employer | allow | allow | no |
| usermgmt.admin | PAGE | usermgmt | allow | no | no |
| usermgmt.admin.toggle-status | ACTION | usermgmt.admin | allow | no | no |
| usermgmt.admin.change-role | ACTION (user_grant_required = true) | usermgmt.admin | allow | no | no |
| usermgmt.dashboard | PAGE | usermgmt | allow | no | no |
| usermgmt.dashboard.clear-cache | ACTION | usermgmt.dashboard | allow | no | no |

### API permissions
| Key | Endpoint |
|-----|----------|

> Note: The route guard for a page requires both its application key and its page key (a child can never bypass its parent).

| api.users.me.read | GET /api/users/me |
| api.users.me.update | PUT /api/users/me |
| api.company.read | GET /api/company |
| api.company.update | PUT /api/company |
| api.company.all.list | GET /api/company/all |
| api.company.read-by-id | GET /api/company/{id} |
| api.admin.users.list | GET /api/admin/users |
| api.admin.users.status | PUT /api/admin/users/{id}/status |
| api.admin.users.role | PUT /api/admin/users/{id}/role |
| api.dashboard.stats | GET /api/dashboard/stats |
| api.dashboard.product | GET /api/dashboard/product/{id} |
| api.dashboard.users-summary | GET /api/dashboard/users-summary |
| api.dashboard.redis-info | GET /api/dashboard/redis-info |
| api.dashboard.cache-clear | DELETE /api/dashboard/cache |
| api.permissions.me | GET /api/permissions/me (any authenticated user) |

## 11. Acceptance criteria coverage
| AC | Covered by |
|----|------------|
| AC1 Role-based navigation | Phase 5 (menu from permissions) |
| AC2 User-level restriction | Section 5 rules 4 and 5, Phase 2 |
| AC3 Role and user combination | Section 5 rule 5 (user_grant_required) |
| AC4 Direct URL blocked | Phase 5 (permissionGuard) |
| AC5 UI actions | Phase 5 (directive) |
| AC6 Unique API identifiers | Section 4.2 and 10, a startup check that fails on duplicate keys |
| AC7 Annotation enforcement | Phase 3 |
| AC8 403 for unauthorized | Phase 3 |
| AC9 401 for bad token | Phase 3 (Spring Security entry point) |
| AC10 Unannotated APIs | Decision D8, Phase 3 test |
| AC11 Trusted identity | Section 5 rule 1 |
| AC12 Header propagation | Existing interceptor (Phase 5 keeps it) |
| AC13 Central evaluation | Section 6 (one enforcement component) |
| AC14 Revocation and cache | Section 7, Phase 4 |
| AC15 Service failure | Decision D6, Phase 4 |
| AC16 Parent and child | Section 5 rule 6 |
| AC17 Regression safety | Phase 6 (migrate one controller at a time) |
| AC18 Automated tests | Section 12 |
| AC19 Documentation | Section 13 |

## 12. Test plan
Backend (JUnit and MockMvc with Spring Security test support):
- Role allow, role deny, multiple roles, deny wins.
- User deny, user_grant_required with and without a user allow, user allow without a role grant.
- Parent denied makes child denied.
- Protected API returns 403 when not permitted and 401 with a missing, invalid or expired token.
- Manipulated headers (X-User-Id, X-Roles, X-Permissions) are ignored.
- Unannotated API behaves as before.
- Cache hit, eviction after a change, TTL expiry.
- Permission provider failure and Redis failure give deny.
- Duplicate permission keys fail at startup.
Frontend (Jasmine and Karma):
- permissionGuard allows and blocks, PermissionService has(), directive hide and disable modes, menu filtering, 401 and 403 handling.

## 13. Documentation to deliver (docs/ACCESS_CONTROL.md)
Permission key conventions, role and user permission configuration, effective-access rules, annotation usage with examples, Angular integration (guard, directive, menu), backend enforcement flow, caching and invalidation policy, error handling (401 and 403), logging, and troubleshooting steps.

## 14. Rules for everyone implementing this plan
- Do one phase at a time and test before moving on.
- Never weaken existing authentication or existing hasRole rules while migrating.
- Do not change Keycloak realm settings, the Keycloak adapter file, silentCheckSsoRedirectUri or onLoad unless a phase says so.
- Never log tokens, passwords or secrets.
- Make a backup before every phase.
