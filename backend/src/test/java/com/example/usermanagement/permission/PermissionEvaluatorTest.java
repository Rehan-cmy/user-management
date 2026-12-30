package com.example.usermanagement.permission;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

class PermissionEvaluatorTest {

    private FakePermissionProvider provider;
    private PermissionEvaluator evaluator;

    @BeforeEach
    void setUp() {
        provider = new FakePermissionProvider();
        evaluator = new PermissionEvaluator(provider);
    }

    @Test
    void testRoleAllow() {
        provider.permissions.add(makePermission("app.test", PermissionType.PAGE, null, false, true));
        provider.rolePermissions.add(makeRoleRp("ADMIN", "app.test", Effect.ALLOW));

        Set<String> effective = evaluator.effectivePermissions("user-1", Set.of("ADMIN"));
        assertTrue(effective.contains("app.test"));
    }

    @Test
    void testRoleDenyBeatsAllow() {
        provider.permissions.add(makePermission("app.test", PermissionType.PAGE, null, false, true));
        provider.rolePermissions.add(makeRoleRp("ADMIN", "app.test", Effect.ALLOW));
        provider.rolePermissions.add(makeRoleRp("EMPLOYER", "app.test", Effect.DENY));

        Set<String> effective = evaluator.effectivePermissions("user-1", Set.of("ADMIN", "EMPLOYER"));
        assertFalse(effective.contains("app.test"));
    }

    @Test
    void testMultipleRolesUnion() {
        provider.permissions.add(makePermission("app.one", PermissionType.PAGE, null, false, true));
        provider.permissions.add(makePermission("app.two", PermissionType.PAGE, null, false, true));
        provider.rolePermissions.add(makeRoleRp("ADMIN", "app.one", Effect.ALLOW));
        provider.rolePermissions.add(makeRoleRp("USER", "app.two", Effect.ALLOW));

        Set<String> effective = evaluator.effectivePermissions("user-1", Set.of("ADMIN", "USER"));
        assertTrue(effective.contains("app.one"));
        assertTrue(effective.contains("app.two"));
    }

    @Test
    void testUserDeny() {
        provider.permissions.add(makePermission("app.test", PermissionType.PAGE, null, false, true));
        provider.rolePermissions.add(makeRoleRp("ADMIN", "app.test", Effect.ALLOW));
        provider.userPermissions.add(makeUserUp("user-1", "app.test", Effect.DENY));

        Set<String> effective = evaluator.effectivePermissions("user-1", Set.of("ADMIN"));
        assertFalse(effective.contains("app.test"));
    }

    @Test
    void testUserGrantRequiredWithAndWithoutUserAllow() {
        Permission p = makePermission("app.sensitive", PermissionType.ACTION, null, true, true);
        provider.permissions.add(p);
        provider.rolePermissions.add(makeRoleRp("ADMIN", "app.sensitive", Effect.ALLOW));

        // Without user allow -> denied because userGrantRequired = true
        Set<String> effectiveWithout = evaluator.effectivePermissions("user-1", Set.of("ADMIN"));
        assertFalse(effectiveWithout.contains("app.sensitive"));

        // With user allow -> allowed
        provider.userPermissions.add(makeUserUp("user-1", "app.sensitive", Effect.ALLOW));
        Set<String> effectiveWith = evaluator.effectivePermissions("user-1", Set.of("ADMIN"));
        assertTrue(effectiveWith.contains("app.sensitive"));
    }

    @Test
    void testUserAllowWithoutRoleGrantStaysDenied() {
        provider.permissions.add(makePermission("app.test", PermissionType.PAGE, null, false, true));
        // No role grant
        provider.userPermissions.add(makeUserUp("user-1", "app.test", Effect.ALLOW));

        Set<String> effective = evaluator.effectivePermissions("user-1", Set.of("ADMIN"));
        assertFalse(effective.contains("app.test"));
    }

    @Test
    void testParentDeniedMeansChildDenied() {
        provider.permissions.add(makePermission("parent", PermissionType.PAGE, null, false, true));
        provider.permissions.add(makePermission("child", PermissionType.ACTION, "parent", false, true));

        // Only child has role allow, parent has NO role allow
        provider.rolePermissions.add(makeRoleRp("ADMIN", "child", Effect.ALLOW));

        Set<String> effective = evaluator.effectivePermissions("user-1", Set.of("ADMIN"));
        assertFalse(effective.contains("child"));
    }

    @Test
    void testUnknownKeyDenied() {
        provider.permissions.add(makePermission("app.test", PermissionType.PAGE, null, false, true));
        provider.rolePermissions.add(makeRoleRp("ADMIN", "unknown.key", Effect.ALLOW));

        Set<String> effective = evaluator.effectivePermissions("user-1", Set.of("ADMIN"));
        assertFalse(effective.contains("unknown.key"));
    }

    // Helpers & Fake Provider
    private Permission makePermission(String key, PermissionType type, String parent, boolean userGrantRequired, boolean active) {
        Permission p = new Permission();
        p.setPermissionKey(key);
        p.setType(type);
        p.setParentKey(parent);
        p.setUserGrantRequired(userGrantRequired);
        p.setActive(active);
        return p;
    }

    private RolePermission makeRoleRp(String role, String key, Effect effect) {
        RolePermission rp = new RolePermission();
        rp.setRoleName(role);
        rp.setPermissionKey(key);
        rp.setEffect(effect);
        return rp;
    }

    private UserPermission makeUserUp(String userId, String key, Effect effect) {
        UserPermission up = new UserPermission();
        up.setKeycloakUserId(userId);
        up.setPermissionKey(key);
        up.setEffect(effect);
        return up;
    }

    static class FakePermissionProvider implements PermissionProvider {
        List<Permission> permissions = new ArrayList<>();
        List<RolePermission> rolePermissions = new ArrayList<>();
        List<UserPermission> userPermissions = new ArrayList<>();

        @Override
        public List<Permission> findAllActivePermissions() {
            return permissions.stream().filter(Permission::isActive).toList();
        }

        @Override
        public List<RolePermission> findRoleRules(Collection<String> roleNames) {
            if (roleNames == null) return Collections.emptyList();
            return rolePermissions.stream().filter(rp -> roleNames.contains(rp.getRoleName())).toList();
        }

        @Override
        public List<UserPermission> findUserRules(String keycloakUserId) {
            if (keycloakUserId == null) return Collections.emptyList();
            return userPermissions.stream().filter(up -> keycloakUserId.equals(up.getKeycloakUserId())).toList();
        }
    }
}
