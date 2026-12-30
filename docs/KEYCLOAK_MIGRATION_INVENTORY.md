# Keycloak Migration Inventory

This document provides a comprehensive inventory of all places reading or writing permission tables in the `user-management` project, analyzes the impact of migrating permissions from the database to Keycloak client roles in the JWT, details the `PermissionProvider` interface methods, seeder metrics, and frontend/personal permission update mechanisms.

---

## 1. Inventory of Permission Table Read/Write Locations

The permission tables are: `permission`, `role_permission`, `user_permission`, and `permission_audit`. Below is every place in the codebase that reads or writes them, grouped by category:

### Group: Seeder
- **Class**: `PermissionSeeder`
- **Method**: `run(String... args)` (calls `seedPermissions()`, `seedRolePermissions()`)
- **File**: `backend/src/main/java/com/example/usermanagement/permission/PermissionSeeder.java`
- **Lines**: 28-36, 38-96, 113-210, 212-220
- **Operation**: Reads `permissionRepository` (`existsById`, `count`), writes `permission` table (`save`), reads `rolePermissionRepository` (`existsByRoleNameAndPermissionKey`, `count`), writes `role_permission` table (`save`).

### Group: Provider
- **Class**: `LocalPermissionProvider`
- **Methods**: `findAllActivePermissions()`, `findRoleRules(Collection<String> roleNames)`, `findUserRules(String keycloakUserId)`
- **File**: `backend/src/main/java/com/example/usermanagement/permission/LocalPermissionProvider.java`
- **Lines**: 25-47
- **Operation**: Reads `permissionRepository.findAll()`, `rolePermissionRepository.findAll()`, and `userPermissionRepository.findAll()` from the database.
- **Class**: `CachedPermissionProvider`
- **Methods**: `findAllActivePermissions()`, `findRoleRules(Collection<String> roleNames)`, `findUserRules(String keycloakUserId)`, `evict(String keycloakUserId)`
- **File**: `backend/src/main/java/com/example/usermanagement/permission/CachedPermissionProvider.java`
- **Lines**: 35-96
- **Operation**: Reads/writes Redis cache for user permissions (`perm:user:<sub>`), and delegates role rules / active permissions to `LocalPermissionProvider` / database.

### Group: Evaluator
- **Class**: `PermissionEvaluator`
- **Methods**: `isAllowed(...)`, `effectivePermissions(String userId, Set<String> roles)`
- **File**: `backend/src/main/java/com/example/usermanagement/permission/PermissionEvaluator.java`
- **Lines**: 17-64
- **Operation**: Reads through `PermissionProvider` (active permissions, role rules, user rules) to compute the effective permission set.
- **Class**: `PermissionStartupCheck`
- **Method**: `run(String... args)` / `check()`
- **File**: `backend/src/main/java/com/example/usermanagement/permission/PermissionStartupCheck.java`
- **Lines**: 30-55
- **Operation**: Reads active permissions via `PermissionProvider` to validate endpoints at startup.

### Group: Cache
- **Class**: `CachedPermissionService`
- **Methods**: `getPermissions(String userId, Set<String> roles)`, `evict(String userId)`, `evictAll()`
- **File**: `backend/src/main/java/com/example/usermanagement/permission/CachedPermissionService.java`
- **Lines**: 39-82
- **Operation**: Caches the final computed effective permissions in Redis (`perm:user:<sub>:<roles hash>`) and invalidates them upon changes.

### Group: Admin Endpoints
- **Class**: `PermissionAdminController`
- **Methods**: `getAccessMatrix()`, `updateAccessMatrix(...)`
- **File**: `backend/src/main/java/com/example/usermanagement/controller/PermissionAdminController.java`
- **Lines**: 54-180
- **Operation**: Reads `permissionRepository` and `rolePermissionRepository` to return the access matrix; writes `rolePermissionRepository` and `permissionAuditRepository` when admin updates role permissions, and calls `cachedPermissionService.evictAll()`.

### Group: Tests
- **Class**: `PermissionEvaluatorTest`
- **Method**: `FakePermissionProvider` inner class and various test cases
- **File**: `backend/src/test/java/com/example/usermanagement/permission/PermissionEvaluatorTest.java`
- **Lines**: 12-118, 136-155
- **Operation**: Uses fake provider and mock data structures for testing evaluation logic.
- **Class**: `CachedPermissionProviderTest`
- **Methods**: Unit tests for caching user rules
- **File**: `backend/src/test/java/com/example/usermanagement/permission/CachedPermissionProviderTest.java`
- **Lines**: 1-138
- **Operation**: Tests Redis integration and local fallback for user rules.
- **Class**: `PermissionAdminControllerTest`
- **Methods**: Unit tests for access matrix controller endpoints
- **File**: `backend/src/test/java/com/example/usermanagement/controller/PermissionAdminControllerTest.java`
- **Lines**: 1-150
- **Operation**: Tests admin controller read/write operations on role permissions and audit repository.

### Group: Frontend Calls
- **Class / Component**: `AccessMatrixComponent`
- **Methods**: `load()`, `save()`
- **File**: `frontend/src/app/components/access-matrix/access-matrix.component.ts`
- **Lines**: 74-91, 130-148
- **Operation**: Calls `api.getAccessMatrix()` and `api.updateAccessMatrix(...)` which correspond to `/api/admin/access-matrix` endpoints interacting with `permission` and `role_permission` tables.

---

## 2. Impact of Migrating to Keycloak Client Roles in JWT

If permissions came from Keycloak client roles in the JWT (`resource_access.access-catalog.roles`, with role names prefixed `perm:`, `grant:`, or `deny:`) instead of the database, the following classes would have to change:

1. **`PermissionSeeder`**: Would become obsolete or no longer seed `permission` and `role_permission` tables into PostgreSQL (since roles and permission definitions reside in Keycloak).
2. **`LocalPermissionProvider`**: Would be replaced or rewritten to extract permission keys, grants, and denies directly from the JWT claims (`resource_access.access-catalog.roles`) rather than querying `permission`, `role_permission`, and `user_permission` database tables.
3. **`CachedPermissionProvider`**: Would need modification or removal, as user-level and role-level permission rule fetching from the database and Redis caching would be superseded by JWT claims parsing (or caching the extracted JWT roles).
4. **`PermissionAdminController`**: Would either need to be removed or refactored to read/write Keycloak roles via Keycloak Admin REST API instead of modifying database `role_permission` tables (since role permissions would be managed in Keycloak).
5. **Repositories (`PermissionRepository`, `RolePermissionRepository`, `UserPermissionRepository`, `PermissionAuditRepository`)**: Would no longer be needed for permission evaluation and admin matrix storage if tables are eliminated.
6. **`PermissionStartupCheck`**: Would need to obtain active permissions from Keycloak or configuration instead of `PermissionProvider` interacting with the database.

---

## 3. Key Specifications

### Exact Method List of the `PermissionProvider` Interface
```java
public interface PermissionProvider {
    List<Permission> findAllActivePermissions();
    List<RolePermission> findRoleRules(Collection<String> roleNames);
    List<UserPermission> findUserRules(String keycloakUserId);
}
```

### Seeder Counts (`PermissionSeeder`)
- **Permission Keys Created**: **32** total permission keys (10 UI permissions + 15 API permissions + 2 Admin access API permissions + 3 Application permissions + 4 Submenu permissions).
- **Role Rows Created**: **38** role permission mapping rows across initial seeding (plus any conditional role assignments for newly seeded items).

### How Changes are Written Today
- **Access Page (Role Permissions)**: Admin edits checkboxes in the Angular `AccessMatrixComponent`, which sends an array of changes (`{ key, role, allowed }`) via `PUT /api/admin/access-matrix`. The backend (`PermissionAdminController`) upserts records into the `role_permission` table, writes an audit record into `permission_audit`, and invalidates all effective permission caches via `CachedPermissionService.evictAll()`.
- **Personal Permission Code (User-Level Overrides)**: Handled entirely via direct SQL statements against the `user_permission` table (e.g. `INSERT INTO user_permission ... ON CONFLICT (...) DO UPDATE SET effect = ...` or `DELETE FROM user_permission ...`), as there is currently no admin UI for personal user overrides.
