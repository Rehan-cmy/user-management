package com.example.usermanagement.permission;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface RolePermissionRepository extends JpaRepository<RolePermission, Long> {
    boolean existsByRoleNameAndPermissionKey(String roleName, String permissionKey);
    Optional<RolePermission> findByRoleNameAndPermissionKey(String roleName, String permissionKey);
}
