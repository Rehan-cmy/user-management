# Project status

Last updated: 2026-10-27. Written for someone who cannot see the screen. This file names files and states what is verified and what is not. It contains no passwords, tokens or secrets.

## Summary

The backend unit tests pass. The app can run in two permission modes: `database` (the default) and `keycloak`. The Keycloak mode is covered by unit tests but has not been run against a live Keycloak server. Several items are still marked Unverified in `docs\ACCESS_CONTROL.md`.

## What is working

- Backend unit tests: 99 tests in 13 test classes, 0 failures, 0 errors, 0 skipped. Source: the surefire reports in `backend\target\surefire-reports\`, from the run on 2026-10-26 at 19:03.
- Permission source switch: `permission.source` selects the mode. The Keycloak mode has its own provider, `KeycloakTokenPermissionProvider`. Tests check that exactly one provider is primary in each mode (`PermissionProviderPrimaryTest`, `PermissionProviderContextTest`).
- Keycloak realm file `keycloak\realm-export.json` defines the clients `springboot-backend` and `angular-frontend`, and the realm roles `ADMIN`, `EMPLOYER` and `USER`.
- Permission catalog file now sits outside the Keycloak import folder: `keycloak-catalog\access-catalog.json`. Keycloak imports every .json file in `keycloak\` at startup, and the old file caused a startup failure.
- Sync script `keycloak\Sync-AccessCatalog.ps1` passes the PowerShell syntax check. It has not been run against Keycloak.

## Recently changed files

Changed on 2026-10-27:
- `keycloak\Sync-AccessCatalog.ps1`: default catalog path is now `..\keycloak-catalog\access-catalog.json`, relative to the script folder. Header comments updated to match.
- `docs\ACCESS_CONTROL.md`: added a rule that no non-realm .json file goes in the `keycloak` folder.
- `docs\STATUS.md`: this file.
- The catalog file was moved from `keycloak\access-catalog.json` to `keycloak-catalog\access-catalog.json`.

Changed on 2026-10-26 (latest backend and frontend work; not in strict time order):
- `backend\src\main\java\com\example\usermanagement\permission\PermissionSeeder.java`, `KeycloakTokenPermissionProvider.java`, `PermissionStartupCheck.java`, `service\KeycloakAdminService.java`
- `backend\src\main\java\com\example\usermanagement\permission\KeycloakAccessAdminService.java`, `KeycloakCatalogClient.java`, `controller\PermissionAdminController.java`
- `backend\src\main\java\com\example\usermanagement\permission\CachedPermissionService.java`, `CachedPermissionProvider.java`, `DatabasePermissionSourceLogger.java`
- Tests for these classes under `backend\src\test\java\com\example\usermanagement\`
- `backend\src\main\java\com\example\usermanagement\controller\CompanyController.java`, `DashboardController.java`, `AdminController.java`, `UserController.java`, `service\UserService.java`
- `frontend\src\app\` components: dashboard, profile, access matrix, app launcher, profile submenu, app routes, and the auth interceptor
- Docs: `docs\ACCESS_CONTROL.md`, `docs\KEYCLOAK_MIGRATION_INVENTORY.md`, `docs\ENDPOINT_INVENTORY.md`

## Permission source default

`permission.source` defaults to `database`. The default is set in code, not in `backend\src\main\resources\application.yml`, which does not set it. Spring reads the environment variable `PERMISSION_SOURCE`. The value is case-sensitive and must be lowercase: `database` or `keycloak`.

## Keycloak roles of the springboot-backend service account

From `keycloak\realm-export.json`:
- `realm-management` client roles: `view-users`, `query-users`

No realm roles are listed for this service account in the export. The live server may differ; this was not checked against a running Keycloak.

## Open problems

1. The Keycloak mode has not been checked against a live Keycloak server. Its startup, token contents and role mapping are Unverified.
2. The sync script has not been run against Keycloak, in dry run, apply or verify mode.
3. `docs\ACCESS_CONTROL.md`, section "Sync script", still says the script reads PostgreSQL through `docker exec`. The script now reads the JSON catalog file. That section is out of date.
4. `docs\ACCESS_CONTROL.md`, section 14, says 54 backend tests. The latest run shows 99. The section is out of date.
5. The `CLAUDE.md` file that the project rules refer to was not found anywhere in `C:\Projects\user-management` on 2026-10-27.
6. In Keycloak mode, a role change made on the Access page does not reach Keycloak tokens until the sync script is run or the change is made in the Keycloak console. This is a known limitation, not yet fixed.
7. Whether `Run_Backend.cmd` passes `PERMISSION_SOURCE` through to the backend is Unverified.
8. The access-token lifetime in Keycloak is Unverified. The realm export sets no value.
9. The access-catalog client is not in `realm-export.json`. It must exist in the running Keycloak realm before the sync script runs. This is Unverified.
10. There are no Angular automated tests and no integration tests.

## Next step

Start Keycloak with the realm import, then run the sync script in verify mode (read-only) to see the differences between Keycloak and the catalog:

```
cd keycloak
.\Sync-AccessCatalog.ps1 -Verify
```

Run it with an admin account for the master realm. The script asks for the username and password at run time. Do not save them in any file. After that, start the backend with `PERMISSION_SOURCE=keycloak` and check the startup log. Record the results in this file.
