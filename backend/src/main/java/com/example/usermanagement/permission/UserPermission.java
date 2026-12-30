package com.example.usermanagement.permission;

import jakarta.persistence.*;

@Entity
@Table(name = "user_permission", uniqueConstraints = {
    @UniqueConstraint(columnNames = {"keycloak_user_id", "permission_key"})
})
public class UserPermission {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "keycloak_user_id", nullable = false)
    private String keycloakUserId;

    @Column(name = "permission_key", nullable = false)
    private String permissionKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Effect effect;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getKeycloakUserId() { return keycloakUserId; }
    public void setKeycloakUserId(String keycloakUserId) { this.keycloakUserId = keycloakUserId; }

    public String getPermissionKey() { return permissionKey; }
    public void setPermissionKey(String permissionKey) { this.permissionKey = permissionKey; }

    public Effect getEffect() { return effect; }
    public void setEffect(Effect effect) { this.effect = effect; }
}
