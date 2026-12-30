package com.example.usermanagement.permission;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface PermissionAuditRepository extends JpaRepository<PermissionAudit, Long> {
}
