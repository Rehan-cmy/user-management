package com.example.usermanagement.permission;

import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

@Component
public class LocalPermissionProvider implements PermissionProvider {

    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final UserPermissionRepository userPermissionRepository;

    public LocalPermissionProvider(PermissionRepository permissionRepository,
                                   RolePermissionRepository rolePermissionRepository,
                                   UserPermissionRepository userPermissionRepository) {
        this.permissionRepository = permissionRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.userPermissionRepository = userPermissionRepository;
    }

    @Override
    public List<Permission> findAllActivePermissions() {
        return permissionRepository.findAll().stream()
                .filter(Permission::isActive)
                .toList();
    }

    @Override
    public List<RolePermission> findRoleRules(Collection<String> roleNames) {
        if (roleNames == null || roleNames.isEmpty()) {
            return Collections.emptyList();
        }
        return rolePermissionRepository.findAll().stream()
                .filter(rp -> roleNames.contains(rp.getRoleName()))
                .toList();
    }

    @Override
    public List<UserPermission> findUserRules(String keycloakUserId) {
        if (keycloakUserId == null || keycloakUserId.isBlank()) {
            return Collections.emptyList();
        }
        return userPermissionRepository.findAll().stream()
                .filter(up -> keycloakUserId.equals(up.getKeycloakUserId()))
                .toList();
    }
}
