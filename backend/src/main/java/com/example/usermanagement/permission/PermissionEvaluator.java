package com.example.usermanagement.permission;

import org.springframework.stereotype.Service;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class PermissionEvaluator {

    private final PermissionProvider permissionProvider;

    public PermissionEvaluator(PermissionProvider permissionProvider) {
        this.permissionProvider = permissionProvider;
    }

    public boolean isAllowed(String userId, Set<String> roles, String permissionKey) {
        if (permissionKey == null || permissionKey.isBlank()) {
            return false;
        }
        return effectivePermissions(userId, roles).contains(permissionKey);
    }

    public Set<String> effectivePermissions(String userId, Set<String> roles) {
        Set<String> upperRoles = roles == null ? Collections.emptySet() :
                roles.stream().filter(Objects::nonNull).map(String::toUpperCase).collect(Collectors.toSet());

        List<Permission> activePermissions = permissionProvider.findAllActivePermissions();
        if (activePermissions.isEmpty()) {
            return Collections.emptySet();
        }

        Map<String, Permission> permMap = new HashMap<>();
        for (Permission p : activePermissions) {
            permMap.put(p.getPermissionKey(), p);
        }

        List<RolePermission> roleRules = permissionProvider.findRoleRules(upperRoles);
        List<UserPermission> userRules = permissionProvider.findUserRules(userId);

        Map<String, List<Effect>> roleEffectsMap = new HashMap<>();
        for (RolePermission rp : roleRules) {
            roleEffectsMap.computeIfAbsent(rp.getPermissionKey(), k -> new ArrayList<>()).add(rp.getEffect());
        }

        Map<String, List<Effect>> userEffectsMap = new HashMap<>();
        for (UserPermission up : userRules) {
            userEffectsMap.computeIfAbsent(up.getPermissionKey(), k -> new ArrayList<>()).add(up.getEffect());
        }

        Set<String> locallyGranted = new HashSet<>();

        for (Permission p : activePermissions) {
            String key = p.getPermissionKey();

            // 1. Role level check
            List<Effect> roleEffects = roleEffectsMap.getOrDefault(key, Collections.emptyList());
            if (roleEffects.contains(Effect.DENY)) {
                continue;
            }
            if (!roleEffects.contains(Effect.ALLOW)) {
                continue;
            }

            // 2. User level check
            List<Effect> userEffects = userEffectsMap.getOrDefault(key, Collections.emptyList());
            if (userEffects.contains(Effect.DENY)) {
                continue;
            }

            // 3. User grant required check
            if (p.isUserGrantRequired()) {
                if (!userEffects.contains(Effect.ALLOW)) {
                    continue;
                }
            }

            locallyGranted.add(key);
        }

        // 4. Parent check for all locally granted permissions
        Set<String> finalEffective = new HashSet<>();
        for (String key : locallyGranted) {
            if (checkParentChain(key, permMap, locallyGranted, new HashSet<>())) {
                finalEffective.add(key);
            }
        }

        return finalEffective;
    }

    private boolean checkParentChain(String key, Map<String, Permission> permMap, Set<String> locallyGranted, Set<String> visited) {
        if (visited.contains(key)) {
            // Cycle detected
            return false;
        }
        visited.add(key);

        Permission p = permMap.get(key);
        if (p == null) {
            return false;
        }

        String parentKey = p.getParentKey();
        if (parentKey == null || parentKey.isBlank()) {
            return true;
        }

        if (!locallyGranted.contains(parentKey)) {
            return false;
        }

        return checkParentChain(parentKey, permMap, locallyGranted, visited);
    }
}
