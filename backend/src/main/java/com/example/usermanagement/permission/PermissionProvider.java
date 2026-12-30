package com.example.usermanagement.permission;

import java.util.Collection;
import java.util.List;

public interface PermissionProvider {
    List<Permission> findAllActivePermissions();
    List<RolePermission> findRoleRules(Collection<String> roleNames);
    List<UserPermission> findUserRules(String keycloakUserId);
}
