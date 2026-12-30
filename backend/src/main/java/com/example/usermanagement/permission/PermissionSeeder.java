package com.example.usermanagement.permission;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Component
@ConditionalOnProperty(name = "permission.source", havingValue = "database", matchIfMissing = true)
public class PermissionSeeder implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(PermissionSeeder.class);
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final Set<String> newlyCreatedAppPermissions = new HashSet<>();
    private final Set<String> newlyCreatedSubmenuPermissions = new HashSet<>();
    private final Set<String> newlyCreatedApiAccessPermissions = new HashSet<>();

    public PermissionSeeder(PermissionRepository permissionRepository,
                            RolePermissionRepository rolePermissionRepository) {
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
    }

    @Override
    @Transactional
    public void run(String... args) {
        seedPermissions();
        seedRolePermissions();
        long pCount = permissionRepository.count();
        long rCount = rolePermissionRepository.count();
        log.info("Permission seed: {} permissions, {} role rows", pCount, rCount);
    }

    private void seedPermissions() {
        // UI permissions (10)
        savePermission("usermgmt", PermissionType.APPLICATION, null, "Root application", false);
        savePermission("usermgmt.profile", PermissionType.PAGE, "usermgmt", "User profile page", false);
        savePermission("usermgmt.profile.save", PermissionType.ACTION, "usermgmt.profile", "Save profile action", false);
        savePermission("usermgmt.employer", PermissionType.PAGE, "usermgmt", "Employer page", false);
        savePermission("usermgmt.employer.save-company", PermissionType.ACTION, "usermgmt.employer", "Save company action", false);
        savePermission("usermgmt.admin", PermissionType.PAGE, "usermgmt", "Admin page", false);
        savePermission("usermgmt.admin.toggle-status", PermissionType.ACTION, "usermgmt.admin", "Toggle status action", false);
        savePermission("usermgmt.admin.change-role", PermissionType.ACTION, "usermgmt.admin", "Change role action", true);
        savePermission("usermgmt.dashboard", PermissionType.PAGE, "usermgmt", "Dashboard page", false);
        savePermission("usermgmt.dashboard.clear-cache", PermissionType.ACTION, "usermgmt.dashboard", "Clear cache action", false);
        // API permissions (15)
        savePermission("api.users.me.read", PermissionType.API, null, "GET /api/users/me", false);
        savePermission("api.users.me.update", PermissionType.API, null, "PUT /api/users/me", false);
        savePermission("api.company.read", PermissionType.API, null, "GET /api/company", false);
        savePermission("api.company.update", PermissionType.API, null, "PUT /api/company", false);
        savePermission("api.company.all.list", PermissionType.API, null, "GET /api/company/all", false);
        savePermission("api.company.read-by-id", PermissionType.API, null, "GET /api/company/{id}", false);
        savePermission("api.admin.users.list", PermissionType.API, null, "GET /api/admin/users", false);
        savePermission("api.admin.users.status", PermissionType.API, null, "PUT /api/admin/users/{id}/status", false);
        savePermission("api.admin.users.role", PermissionType.API, null, "PUT /api/admin/users/{id}/role", false);
        savePermission("api.dashboard.stats", PermissionType.API, null, "GET /api/dashboard/stats", false);
        savePermission("api.dashboard.product", PermissionType.API, null, "GET /api/dashboard/product/{id}", false);
        savePermission("api.dashboard.users-summary", PermissionType.API, null, "GET /api/dashboard/users-summary", false);
        savePermission("api.dashboard.redis-info", PermissionType.API, null, "GET /api/dashboard/redis-info", false);
        savePermission("api.dashboard.cache-clear", PermissionType.API, null, "DELETE /api/dashboard/cache", false);
        savePermission("api.permissions.me", PermissionType.API, null, "GET /api/permissions/me", false);
        // API permissions for admin access matrix (2) — role rows created only when newly seeded
        if (savePermission("api.admin.access.read", PermissionType.API, null, "GET /api/admin/access-matrix", false)) {
            newlyCreatedApiAccessPermissions.add("api.admin.access.read");
        }
        if (savePermission("api.admin.access.update", PermissionType.API, null, "PUT /api/admin/access-matrix", false)) {
            newlyCreatedApiAccessPermissions.add("api.admin.access.update");
        }
        // Application permissions (3) — role rows created only when newly seeded
        if (savePermission("app.employer-portal", PermissionType.APPLICATION, null, "Employer Portal application", false)) {
            newlyCreatedAppPermissions.add("app.employer-portal");
        }
        if (savePermission("app.cache-dashboard", PermissionType.APPLICATION, null, "Cache Dashboard application", false)) {
            newlyCreatedAppPermissions.add("app.cache-dashboard");
        }
        if (savePermission("app.help-desk", PermissionType.APPLICATION, null, "Help Desk application", false)) {
            newlyCreatedAppPermissions.add("app.help-desk");
        }
        // Submenu permissions (4) — role rows created only when newly seeded
        if (savePermission("usermgmt.profile.overview", PermissionType.SUBMENU, "usermgmt.profile", "Profile overview", false)) {
            newlyCreatedSubmenuPermissions.add("usermgmt.profile.overview");
        }
        if (savePermission("usermgmt.profile.security", PermissionType.SUBMENU, "usermgmt.profile", "Profile security", false)) {
            newlyCreatedSubmenuPermissions.add("usermgmt.profile.security");
        }
        if (savePermission("usermgmt.profile.activity", PermissionType.SUBMENU, "usermgmt.profile", "Profile activity", false)) {
            newlyCreatedSubmenuPermissions.add("usermgmt.profile.activity");
        }
        if (savePermission("usermgmt.profile.reports", PermissionType.SUBMENU, "usermgmt.profile", "Profile reports", false)) {
            newlyCreatedSubmenuPermissions.add("usermgmt.profile.reports");
        }
    }

    private boolean savePermission(String key, PermissionType type, String parentKey, String desc, boolean userGrantRequired) {
        if (!permissionRepository.existsById(key)) {
            Permission p = new Permission();
            p.setPermissionKey(key);
            p.setType(type);
            p.setParentKey(parentKey);
            p.setDescription(desc);
            p.setUserGrantRequired(userGrantRequired);
            p.setActive(true);
            permissionRepository.save(p);
            return true;
        }
        return false;
    }

    private void seedRolePermissions() {
        // UI permissions mapping according to section 10:
        // usermgmt: ADMIN, EMPLOYER, USER
        // usermgmt.profile: ADMIN, EMPLOYER, USER
        // usermgmt.profile.save: ADMIN, EMPLOYER, USER
        // usermgmt.employer: ADMIN, EMPLOYER
        // usermgmt.employer.save-company: EMPLOYER
        // usermgmt.admin: ADMIN
        // usermgmt.admin.toggle-status: ADMIN
        // usermgmt.admin.change-role: ADMIN
        // usermgmt.dashboard: ADMIN
        // usermgmt.dashboard.clear-cache: ADMIN
        saveRolePermission("ADMIN", "usermgmt");
        saveRolePermission("EMPLOYER", "usermgmt");
        saveRolePermission("USER", "usermgmt");
        saveRolePermission("ADMIN", "usermgmt.profile");
        saveRolePermission("EMPLOYER", "usermgmt.profile");
        saveRolePermission("USER", "usermgmt.profile");
        saveRolePermission("ADMIN", "usermgmt.profile.save");
        saveRolePermission("EMPLOYER", "usermgmt.profile.save");
        saveRolePermission("USER", "usermgmt.profile.save");
        saveRolePermission("ADMIN", "usermgmt.employer");
        saveRolePermission("EMPLOYER", "usermgmt.employer");
        saveRolePermission("EMPLOYER", "usermgmt.employer.save-company");
        saveRolePermission("ADMIN", "usermgmt.employer.save-company");
        saveRolePermission("ADMIN", "usermgmt.admin");
        saveRolePermission("ADMIN", "usermgmt.admin.toggle-status");
        saveRolePermission("ADMIN", "usermgmt.admin.change-role");
        saveRolePermission("ADMIN", "usermgmt.dashboard");
        saveRolePermission("ADMIN", "usermgmt.dashboard.clear-cache");
        // API permissions mapping according to section 4b:
        // ADMIN, EMPLOYER, USER: api.users.me.read, api.users.me.update, api.permissions.me
        List<String> commonApiKeys = List.of("api.users.me.read", "api.users.me.update", "api.permissions.me");
        for (String role : List.of("ADMIN", "EMPLOYER", "USER")) {
            for (String apiKey : commonApiKeys) {
                saveRolePermission(role, apiKey);
            }
        }
        // EMPLOYER and ADMIN: api.company.read, api.company.update
        saveRolePermission("EMPLOYER", "api.company.read");
        saveRolePermission("ADMIN", "api.company.read");
        saveRolePermission("EMPLOYER", "api.company.update");
        saveRolePermission("ADMIN", "api.company.update");
        // ADMIN only: api.company.all.list
        saveRolePermission("ADMIN", "api.company.all.list");
        // EMPLOYER and ADMIN: api.company.read-by-id
        saveRolePermission("EMPLOYER", "api.company.read-by-id");
        saveRolePermission("ADMIN", "api.company.read-by-id");
        // ADMIN only: api.admin.users.list, api.admin.users.status, api.admin.users.role, api.dashboard.stats, api.dashboard.product, api.dashboard.users-summary, api.dashboard.redis-info, api.dashboard.cache-clear
        List<String> adminApiKeys = List.of(
                "api.admin.users.list",
                "api.admin.users.status",
                "api.admin.users.role",
                "api.dashboard.stats",
                "api.dashboard.product",
                "api.dashboard.users-summary",
                "api.dashboard.redis-info",
                "api.dashboard.cache-clear"
        );
        for (String apiKey : adminApiKeys) {
            saveRolePermission("ADMIN", apiKey);
        }
        // Application permissions: role rows created ONLY when newly seeded
        if (newlyCreatedAppPermissions.contains("app.employer-portal")) {
            saveRolePermission("ADMIN", "app.employer-portal");
            saveRolePermission("EMPLOYER", "app.employer-portal");
        }
        if (newlyCreatedAppPermissions.contains("app.cache-dashboard")) {
            saveRolePermission("ADMIN", "app.cache-dashboard");
        }
        if (newlyCreatedAppPermissions.contains("app.help-desk")) {
            saveRolePermission("ADMIN", "app.help-desk");
            saveRolePermission("EMPLOYER", "app.help-desk");
            saveRolePermission("USER", "app.help-desk");
        }
        // Submenu permissions: role rows created ONLY when newly seeded
        if (newlyCreatedSubmenuPermissions.contains("usermgmt.profile.overview")) {
            saveRolePermission("ADMIN", "usermgmt.profile.overview");
            saveRolePermission("EMPLOYER", "usermgmt.profile.overview");
            saveRolePermission("USER", "usermgmt.profile.overview");
        }
        if (newlyCreatedSubmenuPermissions.contains("usermgmt.profile.security")) {
            saveRolePermission("ADMIN", "usermgmt.profile.security");
            saveRolePermission("EMPLOYER", "usermgmt.profile.security");
            saveRolePermission("USER", "usermgmt.profile.security");
        }
        if (newlyCreatedSubmenuPermissions.contains("usermgmt.profile.activity")) {
            saveRolePermission("ADMIN", "usermgmt.profile.activity");
            saveRolePermission("EMPLOYER", "usermgmt.profile.activity");
        }
        if (newlyCreatedSubmenuPermissions.contains("usermgmt.profile.reports")) {
            saveRolePermission("ADMIN", "usermgmt.profile.reports");
        }
        // API access permissions: ADMIN only, created only when newly seeded
        for (String key : newlyCreatedApiAccessPermissions) {
            saveRolePermission("ADMIN", key);
        }
    }

    private void saveRolePermission(String roleName, String permissionKey) {
        if (!rolePermissionRepository.existsByRoleNameAndPermissionKey(roleName, permissionKey)) {
            RolePermission rp = new RolePermission();
            rp.setRoleName(roleName);
            rp.setPermissionKey(permissionKey);
            rp.setEffect(Effect.ALLOW);
            rolePermissionRepository.save(rp);
        }
    }
}
