package com.example.usermanagement.service;

import org.keycloak.admin.client.Keycloak;
import org.keycloak.admin.client.KeycloakBuilder;
import jakarta.ws.rs.WebApplicationException;
import org.keycloak.representations.idm.UserRepresentation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class KeycloakAdminService {

    private static final Logger log = LoggerFactory.getLogger(KeycloakAdminService.class);

    @Value("${keycloak.auth-server-url}")
    private String serverUrl;

    @Value("${keycloak.realm}")
    private String realm;

    @Value("${keycloak.client-id}")
    private String clientId;

    @Value("${keycloak.client-secret}")
    private String clientSecret;

    private Keycloak keycloak;

    @PostConstruct
    public void init() {
        this.keycloak = KeycloakBuilder.builder()
                .serverUrl(serverUrl)
                .realm(realm)
                .grantType("client_credentials")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .build();
    }

    // Service-account access token. Used by the permission catalog client; never logged.
    public String accessToken() {
        return keycloak.tokenManager().getAccessTokenString();
    }

    public List<UserRepresentation> getAllUsers() {
        try {
            List<UserRepresentation> users = keycloak.realm(realm).users().list();
            log.info("Keycloak returned {} users for realm {}", users.size(), realm);
            return users;
        } catch (Exception e) {
            // Rethrow: a failed lookup and a genuinely empty realm must not look the same
            // to the caller, otherwise /api/admin/users just renders as an empty table.
            log.error("Failed to list users for realm {}: {}", realm, e.getMessage(), e);
            throw new RuntimeException("Could not reach Keycloak to list users: " + e.getMessage(), e);
        }
    }

    public List<String> getUserRoles(String userId) {
        return keycloak.realm(realm).users().get(userId).roles().realmLevel().listAll()
                .stream().map(r -> r.getName()).toList();
    }

    public void setUserStatus(String userId, boolean enabled) {
        UserRepresentation user = keycloak.realm(realm).users().get(userId).toRepresentation();
        user.setEnabled(enabled);
        keycloak.realm(realm).users().get(userId).update(user);
    }

    // Best-effort logout of all sessions for the user. Never throws; logs a WARN on failure.
    public void logoutUser(String userId) {
        try {
            keycloak.realm(realm).users().get(userId).logout();
        } catch (Exception e) {
            int status = -1;
            if (e instanceof WebApplicationException wae && wae.getResponse() != null) {
                status = wae.getResponse().getStatus();
            }
            log.warn("Keycloak logout failed for user {}: status {}", userId, status);
        }
    }

    public long countEnabledAdmins() {
        return getAllUsers().stream()
                .filter(u -> Boolean.TRUE.equals(u.isEnabled()))
                .filter(u -> getUserRoles(u.getId()).contains("ADMIN"))
                .count();
    }

    private static final List<String> APP_ROLES = List.of("ADMIN", "EMPLOYER", "USER");

    // Counts per role, enabled/disabled and total, built from the same calls /api/admin/users uses.
    // LinkedHashMap so the JSON key order is stable and the value stays JDK-serializable for Redis.
    @Cacheable("usersSummary")
    public Map<String, Object> usersSummary() {
        var users = getAllUsers();
        Map<String, Long> byRole = new LinkedHashMap<>();
        APP_ROLES.forEach(r -> byRole.put(r, 0L));

        long enabled = 0;
        for (var user : users) {
            if (Boolean.TRUE.equals(user.isEnabled())) {
                enabled++;
            }
            for (String role : getUserRoles(user.getId())) {
                if (byRole.containsKey(role)) {
                    byRole.merge(role, 1L, Long::sum);
                }
            }
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("byRole", byRole);
        summary.put("enabled", enabled);
        summary.put("disabled", users.size() - enabled);
        summary.put("total", users.size());
        return summary;
    }

    // Swaps the user between the app roles only. Default roles such as
    // default-roles-<realm> and offline_access are left alone on purpose.
    public void setUserRole(String userId, String role) {
        var resource = keycloak.realm(realm).users().get(userId);
        var current = resource.roles().realmLevel().listAll();

        var toRemove = current.stream().filter(r -> APP_ROLES.contains(r.getName())).toList();
        if (!toRemove.isEmpty()) {
            resource.roles().realmLevel().remove(toRemove);
        }

        var target = keycloak.realm(realm).roles().list().stream()
                .filter(r -> r.getName().equals(role))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown role: " + role));
        resource.roles().realmLevel().add(List.of(target));
    }
}
