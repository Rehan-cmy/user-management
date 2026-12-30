package com.example.usermanagement.controller;

import com.example.usermanagement.permission.CachedPermissionService;
import com.example.usermanagement.permission.Effect;
import com.example.usermanagement.permission.KeycloakAccessAdminService;
import com.example.usermanagement.permission.Permission;
import com.example.usermanagement.permission.PermissionAudit;
import com.example.usermanagement.permission.PermissionAuditRepository;
import com.example.usermanagement.permission.PermissionRepository;
import com.example.usermanagement.permission.PermissionType;
import com.example.usermanagement.permission.RequirePermission;
import com.example.usermanagement.permission.RolePermission;
import com.example.usermanagement.permission.RolePermissionRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class PermissionAdminController {

    private static final Set<String> MANAGED_ROLES = Set.of("EMPLOYER", "USER");
    private static final List<String> MATRIX_ROLES = List.of("EMPLOYER", "USER");

    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final PermissionAuditRepository permissionAuditRepository;
    private final CachedPermissionService cachedPermissionService;
    // Present only in keycloak mode. When it is absent, the matrix is read and written in PostgreSQL.
    private final ObjectProvider<KeycloakAccessAdminService> keycloakAccess;

    public PermissionAdminController(PermissionRepository permissionRepository,
                                    RolePermissionRepository rolePermissionRepository,
                                    PermissionAuditRepository permissionAuditRepository,
                                    CachedPermissionService cachedPermissionService,
                                    ObjectProvider<KeycloakAccessAdminService> keycloakAccess) {
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.permissionAuditRepository = permissionAuditRepository;
        this.cachedPermissionService = cachedPermissionService;
        this.keycloakAccess = keycloakAccess;
    }

    @GetMapping("/access-matrix")
    @RequirePermission("api.admin.access.read")
    @Transactional(readOnly = true)
    public ResponseEntity<List<Map<String, Object>>> getAccessMatrix() {
        KeycloakAccessAdminService keycloak = keycloakAccess.getIfAvailable();
        if (keycloak != null) {
            return ResponseEntity.ok(keycloak.readMatrix());
        }
        return ResponseEntity.ok(buildMatrix());
    }

    @PutMapping("/access-matrix")
    @RequirePermission("api.admin.access.update")
    @Transactional
    public ResponseEntity<?> updateAccessMatrix(@AuthenticationPrincipal Jwt jwt,
                                                @RequestBody List<Map<String, Object>> updates) {
        if (updates == null) {
            return ResponseEntity.badRequest().build();
        }

        KeycloakAccessAdminService keycloak = keycloakAccess.getIfAvailable();

        // Validate everything first so an invalid request does not partially apply.
        for (Map<String, Object> item : updates) {
            if (item == null) {
                return ResponseEntity.badRequest().build();
            }
            String role = asString(item.get("role"));
            String key = asString(item.get("key"));
            Object allowedRaw = item.get("allowed");

            if (role == null || !MANAGED_ROLES.contains(role)) {
                return ResponseEntity.badRequest().build();
            }
            if (!isValidKey(key, keycloak)) {
                return ResponseEntity.badRequest().build();
            }
            if (!(allowedRaw instanceof Boolean)) {
                return ResponseEntity.badRequest().build();
            }
        }

        String changedBy = jwt != null ? jwt.getSubject() : null;

        if (keycloak != null) {
            applyToKeycloak(keycloak, changedBy, updates);
            return ResponseEntity.ok(keycloak.readMatrix());
        }

        for (Map<String, Object> item : updates) {
            String role = asString(item.get("role"));
            String key = asString(item.get("key"));
            boolean allowed = (Boolean) item.get("allowed");

            Effect newEffect = allowed ? Effect.ALLOW : Effect.DENY;

            Optional<RolePermission> existing = rolePermissionRepository.findByRoleNameAndPermissionKey(role, key);
            Effect oldEffect = existing.map(RolePermission::getEffect).orElse(null);

            if (oldEffect == newEffect) {
                // No real change; ensure row exists is already handled by existing presence.
                if (existing.isEmpty()) {
                    RolePermission rp = new RolePermission();
                    rp.setRoleName(role);
                    rp.setPermissionKey(key);
                    rp.setEffect(newEffect);
                    rolePermissionRepository.save(rp);

                    PermissionAudit audit = new PermissionAudit();
                    audit.setChangedBy(changedBy);
                    audit.setTarget("role:" + role);
                    audit.setPermissionKey(key);
                    audit.setOldEffect(null);
                    audit.setNewEffect(newEffect);
                    audit.setChangedAt(Instant.now());
                    permissionAuditRepository.save(audit);
                }
                continue;
            }

            RolePermission rp = existing.orElseGet(() -> {
                RolePermission created = new RolePermission();
                created.setRoleName(role);
                created.setPermissionKey(key);
                return created;
            });
            rp.setEffect(newEffect);
            rolePermissionRepository.save(rp);

            PermissionAudit audit = new PermissionAudit();
            audit.setChangedBy(changedBy);
            audit.setTarget("role:" + role);
            audit.setPermissionKey(key);
            audit.setOldEffect(oldEffect);
            audit.setNewEffect(newEffect);
            audit.setChangedAt(Instant.now());
            permissionAuditRepository.save(audit);
        }

        cachedPermissionService.evictAll();
        return ResponseEntity.ok(buildMatrix());
    }

    private boolean isValidKey(String key, KeycloakAccessAdminService keycloak) {
        if (key == null || key.isBlank() || "usermgmt".equals(key)) {
            return false;
        }
        if (keycloak != null) {
            return keycloak.isManagedKey(key);
        }
        Optional<Permission> permission = permissionRepository.findById(key);
        if (permission.isEmpty() || !permission.get().isActive()) {
            return false;
        }
        PermissionType type = permission.get().getType();
        return type == PermissionType.SUBMENU || type == PermissionType.APPLICATION;
    }

    private List<Map<String, Object>> buildMatrix() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Permission permission : permissionRepository.findAll()) {
            if (!permission.isActive()) {
                continue;
            }
            if ("usermgmt".equals(permission.getPermissionKey())) {
                continue;
            }
            PermissionType type = permission.getType();
            if (type != PermissionType.SUBMENU && type != PermissionType.APPLICATION) {
                continue;
            }

            Map<String, String> roles = new LinkedHashMap<>();
            for (String role : MATRIX_ROLES) {
                Optional<RolePermission> rp = rolePermissionRepository.findByRoleNameAndPermissionKey(role, permission.getPermissionKey());
                roles.put(role, rp.map(r -> r.getEffect().name()).orElse("NONE"));
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", permission.getPermissionKey());
            row.put("type", type.name());
            row.put("parentKey", permission.getParentKey());
            row.put("description", permission.getDescription());
            row.put("roles", roles);
            rows.add(row);
        }

        rows.sort(new Comparator<Map<String, Object>>() {
            @Override
            public int compare(Map<String, Object> a, Map<String, Object> b) {
                int c = String.valueOf(a.get("type")).compareTo(String.valueOf(b.get("type")));
                if (c != 0) return c;
                String pa = (String) a.get("parentKey");
                String pb = (String) b.get("parentKey");
                if (pa == null && pb == null) c = 0;
                else if (pa == null) c = -1;
                else if (pb == null) c = 1;
                else c = pa.compareTo(pb);
                if (c != 0) return c;
                return String.valueOf(a.get("key")).compareTo(String.valueOf(b.get("key")));
            }
        });
        return rows;
    }

    // Keycloak mode: writes the matrix to Keycloak and still audits to permission_audit.
    // Each change is applied on its own, so a failure part-way leaves earlier changes in Keycloak.
    private void applyToKeycloak(KeycloakAccessAdminService keycloak, String changedBy, List<Map<String, Object>> updates) {
        for (Map<String, Object> item : updates) {
            String role = asString(item.get("role"));
            String key = asString(item.get("key"));
            boolean allowed = (Boolean) item.get("allowed");

            Effect newEffect = allowed ? Effect.ALLOW : Effect.DENY;
            Effect oldEffect = keycloak.currentEffect(role, key);
            if (oldEffect == newEffect) {
                continue;
            }
            keycloak.applyChange(key, role, allowed);
            permissionAuditRepository.save(auditRow(changedBy, role, key, oldEffect, newEffect));
        }
    }

    private PermissionAudit auditRow(String changedBy, String role, String key, Effect oldEffect, Effect newEffect) {
        PermissionAudit audit = new PermissionAudit();
        audit.setChangedBy(changedBy);
        audit.setTarget("role:" + role);
        audit.setPermissionKey(key);
        audit.setOldEffect(oldEffect);
        audit.setNewEffect(newEffect);
        audit.setChangedAt(Instant.now());
        return audit;
    }

    private String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
