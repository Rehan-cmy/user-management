package com.example.usermanagement.permission;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.*;

@Component
@Primary
@ConditionalOnProperty(name = "permission.source", havingValue = "keycloak")
public class KeycloakTokenPermissionProvider implements PermissionProvider {

    private static final Logger log = LoggerFactory.getLogger(KeycloakTokenPermissionProvider.class);

    private final KeycloakCatalogClient catalogClient;

    public KeycloakTokenPermissionProvider(KeycloakCatalogClient catalogClient) {
        this.catalogClient = catalogClient;
        log.info("Permission source: keycloak");
    }

    @Override
    public List<Permission> findAllActivePermissions() {
        return catalogClient.permissions().stream()
                .filter(Permission::isActive)
                .toList();
    }

    @Override
    public List<RolePermission> findRoleRules(Collection<String> roleNames) {
        List<String> tokenRoles = getClientRolesFromToken();
        if (tokenRoles.isEmpty()) {
            return Collections.emptyList();
        }

        String roleName = (roleNames != null && !roleNames.isEmpty())
                ? roleNames.iterator().next()
                : "TOKEN";

        List<RolePermission> rules = new ArrayList<>();
        for (String role : tokenRoles) {
            if (role == null) continue;

            if (role.startsWith("perm:")) {
                String key = role.substring(5);
                if (!key.isBlank()) {
                    RolePermission rp = new RolePermission();
                    rp.setRoleName(roleName);
                    rp.setPermissionKey(key);
                    rp.setEffect(Effect.ALLOW);
                    rules.add(rp);
                }
            } else if (role.startsWith("deny:")) {
                String key = role.substring(5);
                if (!key.isBlank()) {
                    RolePermission rp = new RolePermission();
                    rp.setRoleName(roleName);
                    rp.setPermissionKey(key);
                    rp.setEffect(Effect.DENY);
                    rules.add(rp);
                }
            }
        }
        return rules;
    }

    @Override
    public List<UserPermission> findUserRules(String keycloakUserId) {
        List<String> tokenRoles = getClientRolesFromToken();
        if (tokenRoles.isEmpty()) {
            return Collections.emptyList();
        }

        String userId = (keycloakUserId != null) ? keycloakUserId : "";

        List<UserPermission> rules = new ArrayList<>();
        for (String role : tokenRoles) {
            if (role == null) continue;

            if (role.startsWith("grant:")) {
                String key = role.substring(6);
                if (!key.isBlank()) {
                    UserPermission up = new UserPermission();
                    up.setKeycloakUserId(userId);
                    up.setPermissionKey(key);
                    up.setEffect(Effect.ALLOW);
                    rules.add(up);
                }
            } else if (role.startsWith("deny:")) {
                String key = role.substring(5);
                if (!key.isBlank()) {
                    UserPermission up = new UserPermission();
                    up.setKeycloakUserId(userId);
                    up.setPermissionKey(key);
                    up.setEffect(Effect.DENY);
                    rules.add(up);
                }
            }
        }
        return rules;
    }

    @SuppressWarnings("unchecked")
    private List<String> getClientRolesFromToken() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            return Collections.emptyList();
        }

        Jwt jwt = null;
        if (auth instanceof JwtAuthenticationToken jwtAuth) {
            jwt = jwtAuth.getToken();
        } else if (auth.getPrincipal() instanceof Jwt principalJwt) {
            jwt = principalJwt;
        }

        if (jwt == null) {
            return Collections.emptyList();
        }

        Map<String, Object> resourceAccess = jwt.getClaimAsMap("resource_access");
        if (resourceAccess == null) {
            return Collections.emptyList();
        }

        Object accessCatalogObj = resourceAccess.get("access-catalog");
        if (!(accessCatalogObj instanceof Map)) {
            return Collections.emptyList();
        }

        Map<String, Object> accessCatalog = (Map<String, Object>) accessCatalogObj;
        Object rolesObj = accessCatalog.get("roles");
        if (!(rolesObj instanceof Collection)) {
            return Collections.emptyList();
        }

        Collection<?> rawRoles = (Collection<?>) rolesObj;
        List<String> result = new ArrayList<>();
        for (Object r : rawRoles) {
            if (r != null) {
                result.add(r.toString());
            }
        }
        return result;
    }
}
