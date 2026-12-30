package com.example.usermanagement.permission;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UserPermissionRepository extends JpaRepository<UserPermission, Long> {
    boolean existsByKeycloakUserIdAndPermissionKey(String keycloakUserId, String permissionKey);
}
