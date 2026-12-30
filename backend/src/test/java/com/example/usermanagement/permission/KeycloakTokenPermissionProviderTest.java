package com.example.usermanagement.permission;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@org.junit.jupiter.api.extension.ExtendWith(MockitoExtension.class)
class KeycloakTokenPermissionProviderTest {

    @Mock
    private KeycloakCatalogClient catalogClient;

    private KeycloakTokenPermissionProvider provider;

    @BeforeEach
    void setUp() {
        provider = new KeycloakTokenPermissionProvider(catalogClient);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void prefixParsing_allowsPermAndDenyForRoles() {
        Jwt jwt = mock(Jwt.class);
        when(jwt.getClaimAsMap("resource_access")).thenReturn(Map.of(
                "access-catalog", Map.of("roles", List.of("perm:api.read", "deny:api.write", "other:role"))
        ));

        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);

        List<RolePermission> roleRules = provider.findRoleRules(Set.of("ADMIN"));
        assertEquals(2, roleRules.size());
        assertEquals("api.read", roleRules.get(0).getPermissionKey());
        assertEquals(Effect.ALLOW, roleRules.get(0).getEffect());
        assertEquals("api.write", roleRules.get(1).getPermissionKey());
        assertEquals(Effect.DENY, roleRules.get(1).getEffect());
    }

    @Test
    void missingClaim_givesEmpty() {
        Jwt jwt = mock(Jwt.class);
        when(jwt.getClaimAsMap("resource_access")).thenReturn(null);

        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);

        assertTrue(provider.findRoleRules(Set.of("ADMIN")).isEmpty());
        assertTrue(provider.findUserRules("user-1").isEmpty());
    }

    @Test
    void otherPrefixesIgnored() {
        Jwt jwt = mock(Jwt.class);
        when(jwt.getClaimAsMap("resource_access")).thenReturn(Map.of(
                "access-catalog", Map.of("roles", List.of("unknown:prefix", "perm:", "grant:"))
        ));

        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);

        assertTrue(provider.findRoleRules(Set.of("ADMIN")).isEmpty());
        assertTrue(provider.findUserRules("user-1").isEmpty());
    }

    @Test
    void denyMapsToDenyAndGrantMapsToAllow() {
        Jwt jwt = mock(Jwt.class);
        when(jwt.getClaimAsMap("resource_access")).thenReturn(Map.of(
                "access-catalog", Map.of("roles", List.of("grant:api.special", "deny:api.special"))
        ));

        JwtAuthenticationToken auth = new JwtAuthenticationToken(jwt);
        SecurityContext ctx = SecurityContextHolder.createEmptyContext();
        ctx.setAuthentication(auth);
        SecurityContextHolder.setContext(ctx);

        List<UserPermission> userRules = provider.findUserRules("user-1");
        assertEquals(2, userRules.size());
        assertEquals(Effect.ALLOW, userRules.get(0).getEffect());
        assertEquals(Effect.DENY, userRules.get(1).getEffect());
    }

    @Test
    void findAllActivePermissions_comesFromCatalogAndDropsInactive() {
        Permission active = new Permission();
        active.setPermissionKey("usermgmt.profile");
        active.setActive(true);
        Permission inactive = new Permission();
        inactive.setPermissionKey("usermgmt.old");
        inactive.setActive(false);
        when(catalogClient.permissions()).thenReturn(List.of(active, inactive));

        List<Permission> result = provider.findAllActivePermissions();

        assertEquals(1, result.size());
        assertEquals("usermgmt.profile", result.get(0).getPermissionKey());
    }

    @Test
    void noJwt_givesEmpty() {
        SecurityContextHolder.clearContext();
        assertTrue(provider.findRoleRules(Set.of("ADMIN")).isEmpty());
        assertTrue(provider.findUserRules("user-1").isEmpty());
    }
}
