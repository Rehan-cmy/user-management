package com.example.usermanagement.permission;

import jakarta.persistence.*;

@Entity
@Table(name = "role_permission", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"role_name", "permission_key"})
})
public class RolePermission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "role_name", nullable = false)
    private String roleName;

    @Column(name = "permission_key", nullable = false)
    private String permissionKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Effect effect;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getRoleName() { return roleName; }
    public void setRoleName(String roleName) { this.roleName = roleName; }

    public String getPermissionKey() { return permissionKey; }
    public void setPermissionKey(String permissionKey) { this.permissionKey = permissionKey; }

    public Effect getEffect() { return effect; }
    public void setEffect(Effect effect) { this.effect = effect; }
}
