package com.example.usermanagement.controller;

import com.example.usermanagement.permission.CachedPermissionService;
import com.example.usermanagement.permission.Effect;
import com.example.usermanagement.permission.KeycloakAccessAdminService;
import com.example.usermanagement.permission.Permission;
import com.example.usermanagement.permission.PermissionAudit;
import com.example.usermanagement.permission.PermissionAuditRepository;
import com.example.usermanagement.permission.PermissionRepository;
import com.example.usermanagement.permission.PermissionType;
import com.example.usermanagement.permission.RolePermission;
import com.example.usermanagement.permission.RolePermissionRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.jwt.Jwt;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PermissionAdminControllerTest {

    @Mock
    private PermissionRepository permissionRepository;

    @Mock
    private RolePermissionRepository rolePermissionRepository;

    @Mock
    private PermissionAuditRepository auditRepository;

    @Mock
    private CachedPermissionService cachedPermissionService;

    // Unstubbed, this returns null, which is database mode.
    @Mock
    private ObjectProvider<KeycloakAccessAdminService> keycloakAccess;

    @Mock
    private KeycloakAccessAdminService keycloakService;

    private PermissionAdminController controller() {
        return new PermissionAdminController(permissionRepository, rolePermissionRepository, auditRepository, cachedPermissionService, keycloakAccess);
    }

    private Permission permission(String key, PermissionType type, boolean active) {
        Permission p = new Permission();
        p.setPermissionKey(key);
        p.setType(type);
        p.setActive(active);
        return p;
    }

    private Map<String, Object> item(String key, String role, boolean allowed) {
        return Map.of("key", key, "role", role, "allowed", allowed);
    }

    private Jwt jwt() {
        return Jwt.withTokenValue("t").header("alg", "none").subject("admin-1").build();
    }

    @Test
    void rejectsAdminRole() {
        ResponseEntity<?> response = controller().updateAccessMatrix(jwt(), List.of(item("app.help-desk", "ADMIN", true)));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(rolePermissionRepository, auditRepository, cachedPermissionService);
    }

    @Test
    void rejectsUnknownKey() {
        when(permissionRepository.findById("nope")).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller().updateAccessMatrix(jwt(), List.of(item("nope", "USER", true)));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(rolePermissionRepository, auditRepository, cachedPermissionService);
    }

    @Test
    void rejectsUsermgmtKey() {
        ResponseEntity<?> response = controller().updateAccessMatrix(jwt(), List.of(item("usermgmt", "USER", true)));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(rolePermissionRepository, auditRepository, cachedPermissionService);
    }

    @Test
    void allowCreatesAllowRowAndAuditsAndEvicts() {
        Permission p = permission("app.help-desk", PermissionType.APPLICATION, true);
        when(permissionRepository.findById("app.help-desk")).thenReturn(Optional.of(p));
        when(rolePermissionRepository.findByRoleNameAndPermissionKey("USER", "app.help-desk")).thenReturn(Optional.empty());

        ResponseEntity<?> response = controller().updateAccessMatrix(jwt(), List.of(item("app.help-desk", "USER", true)));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        ArgumentCaptor<RolePermission> rpCaptor = ArgumentCaptor.forClass(RolePermission.class);
        verify(rolePermissionRepository).save(rpCaptor.capture());
        assertThat(rpCaptor.getValue().getEffect()).isEqualTo(Effect.ALLOW);
        verify(auditRepository).save(any(PermissionAudit.class));
        verify(cachedPermissionService).evictAll();
    }

    @Test
    void denySetsDenyAndAudits() {
        Permission p = permission("app.help-desk", PermissionType.APPLICATION, true);
        RolePermission existing = new RolePermission();
        existing.setRoleName("USER");
        existing.setPermissionKey("app.help-desk");
        existing.setEffect(Effect.ALLOW);
        when(permissionRepository.findById("app.help-desk")).thenReturn(Optional.of(p));
        when(rolePermissionRepository.findByRoleNameAndPermissionKey("USER", "app.help-desk")).thenReturn(Optional.of(existing));

        ResponseEntity<?> response = controller().updateAccessMatrix(jwt(), List.of(item("app.help-desk", "USER", false)));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        ArgumentCaptor<RolePermission> rpCaptor = ArgumentCaptor.forClass(RolePermission.class);
        verify(rolePermissionRepository).save(rpCaptor.capture());
        assertThat(rpCaptor.getValue().getEffect()).isEqualTo(Effect.DENY);
        verify(auditRepository).save(any(PermissionAudit.class));
        verify(cachedPermissionService).evictAll();
    }

    @Test
    void noChangeDoesNotAudit() {
        Permission p = permission("app.help-desk", PermissionType.APPLICATION, true);
        RolePermission existing = new RolePermission();
        existing.setRoleName("USER");
        existing.setPermissionKey("app.help-desk");
        existing.setEffect(Effect.ALLOW);
        when(permissionRepository.findById("app.help-desk")).thenReturn(Optional.of(p));
        when(rolePermissionRepository.findByRoleNameAndPermissionKey("USER", "app.help-desk")).thenReturn(Optional.of(existing));

        ResponseEntity<?> response = controller().updateAccessMatrix(jwt(), List.of(item("app.help-desk", "USER", true)));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(rolePermissionRepository, never()).save(any());
        verify(auditRepository, never()).save(any());
        verify(cachedPermissionService).evictAll();
    }

    @Test
    void keycloakModeReadsTheMatrixFromKeycloak() {
        when(keycloakAccess.getIfAvailable()).thenReturn(keycloakService);
        when(keycloakService.readMatrix()).thenReturn(List.of(Map.of("key", "app.x")));

        ResponseEntity<List<Map<String, Object>>> response = controller().getAccessMatrix();

        assertThat(response.getBody()).containsExactly(Map.of("key", "app.x"));
        verifyNoInteractions(permissionRepository, rolePermissionRepository);
    }

    @Test
    void databaseModeReadsTheMatrixFromPostgresAndNotKeycloak() {
        when(permissionRepository.findAll()).thenReturn(List.of());

        ResponseEntity<List<Map<String, Object>>> response = controller().getAccessMatrix();

        assertThat(response.getBody()).isEmpty();
        verify(permissionRepository).findAll();
        verifyNoInteractions(keycloakService);
    }

    @Test
    void keycloakModeRejectsAKeyTheCatalogDoesNotAllow() {
        when(keycloakAccess.getIfAvailable()).thenReturn(keycloakService);
        when(keycloakService.isManagedKey("usermgmt.admin")).thenReturn(false);

        ResponseEntity<?> response = controller().updateAccessMatrix(jwt(), List.of(item("usermgmt.admin", "USER", true)));

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verify(keycloakService, never()).applyChange(anyString(), anyString(), anyBoolean());
        verifyNoInteractions(permissionRepository, rolePermissionRepository, auditRepository);
    }

    @Test
    void keycloakModeWritesTheChangeToKeycloakAndAuditsIt() {
        when(keycloakAccess.getIfAvailable()).thenReturn(keycloakService);
        when(keycloakService.isManagedKey("app.x")).thenReturn(true);
        when(keycloakService.currentEffect("USER", "app.x")).thenReturn(null);
        when(keycloakService.readMatrix()).thenReturn(List.of());

        controller().updateAccessMatrix(jwt(), List.of(item("app.x", "USER", true)));

        verify(keycloakService).applyChange("app.x", "USER", true);
        ArgumentCaptor<PermissionAudit> audit = ArgumentCaptor.forClass(PermissionAudit.class);
        verify(auditRepository).save(audit.capture());
        assertThat(audit.getValue().getOldEffect()).isNull();
        assertThat(audit.getValue().getNewEffect()).isEqualTo(Effect.ALLOW);
        verifyNoInteractions(rolePermissionRepository, permissionRepository, cachedPermissionService);
    }

    @Test
    void keycloakModeSkipsAnUnchangedCell() {
        when(keycloakAccess.getIfAvailable()).thenReturn(keycloakService);
        when(keycloakService.isManagedKey("app.x")).thenReturn(true);
        when(keycloakService.currentEffect("USER", "app.x")).thenReturn(Effect.ALLOW);
        when(keycloakService.readMatrix()).thenReturn(List.of());

        controller().updateAccessMatrix(jwt(), List.of(item("app.x", "USER", true)));

        verify(keycloakService, never()).applyChange(anyString(), anyString(), anyBoolean());
        verifyNoInteractions(auditRepository);
    }
}