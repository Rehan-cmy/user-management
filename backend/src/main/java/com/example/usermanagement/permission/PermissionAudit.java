package com.example.usermanagement.permission;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "permission_audit")
public class PermissionAudit {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "changed_by")
    private String changedBy;

    private String target;

    @Column(name = "permission_key")
    private String permissionKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "old_effect")
    private Effect oldEffect;

    @Enumerated(EnumType.STRING)
    @Column(name = "new_effect")
    private Effect newEffect;

    @Column(name = "changed_at")
    private Instant changedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }

    public String getChangedBy() { return changedBy; }
    public void setChangedBy(String changedBy) { this.changedBy = changedBy; }

    public String getTarget() { return target; }
    public void setTarget(String target) { this.target = target; }

    public String getPermissionKey() { return permissionKey; }
    public void setPermissionKey(String permissionKey) { this.permissionKey = permissionKey; }

    public Effect getOldEffect() { return oldEffect; }
    public void setOldEffect(Effect oldEffect) { this.oldEffect = oldEffect; }

    public Effect getNewEffect() { return newEffect; }
    public void setNewEffect(Effect newEffect) { this.newEffect = newEffect; }

    public Instant getChangedAt() { return changedAt; }
    public void setChangedAt(Instant changedAt) { this.changedAt = changedAt; }
}
