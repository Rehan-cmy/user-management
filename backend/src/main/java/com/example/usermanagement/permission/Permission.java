package com.example.usermanagement.permission;

import jakarta.persistence.*;

@Entity
@Table(name = "permission")
public class Permission {
    @Id
    @Column(name = "permission_key")
    private String permissionKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PermissionType type;

    @Column(name = "parent_key")
    private String parentKey;

    private String description;

    @Column(name = "user_grant_required")
    private boolean userGrantRequired;

    private boolean active = true;

    public String getPermissionKey() { return permissionKey; }
    public void setPermissionKey(String permissionKey) { this.permissionKey = permissionKey; }

    public PermissionType getType() { return type; }
    public void setType(PermissionType type) { this.type = type; }

    public String getParentKey() { return parentKey; }
    public void setParentKey(String parentKey) { this.parentKey = parentKey; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public boolean isUserGrantRequired() { return userGrantRequired; }
    public void setUserGrantRequired(boolean userGrantRequired) { this.userGrantRequired = userGrantRequired; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
