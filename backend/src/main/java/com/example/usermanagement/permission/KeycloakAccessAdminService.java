package com.example.usermanagement.permission;

import com.example.usermanagement.service.KeycloakAdminService;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads and writes the access matrix in Keycloak (keycloak mode only).
 * For EMPLOYER and USER, a realm role has the client role perm:&lt;key&gt; (ALLOW) or deny:&lt;key&gt; (DENY)
 * as a composite. Personal grants are not handled here.
 */
@Service
@ConditionalOnProperty(name = "permission.source", havingValue = "keycloak")
public class KeycloakAccessAdminService {

    static final List<String> MATRIX_ROLES = List.of("EMPLOYER", "USER");
    private static final String ALLOW_PREFIX = "perm:";
    private static final String DENY_PREFIX = "deny:";
    private static final String VIEW_RIGHT = "view-realm and view-clients";
    private static final String MANAGE_CLIENTS = "manage-clients";
    private static final String MANAGE_REALM = "manage-realm";

    private final RestClient restClient;
    private final KeycloakAdminService adminService;
    private final KeycloakCatalogClient catalog;
    private final String serverUrl;
    private final String realm;

    public KeycloakAccessAdminService(RestClient.Builder restClientBuilder,
                                      KeycloakAdminService adminService,
                                      KeycloakCatalogClient catalog,
                                      @Value("${keycloak.auth-server-url}") String serverUrl,
                                      @Value("${keycloak.realm}") String realm) {
        this.restClient = restClientBuilder.build();
        this.adminService = adminService;
        this.catalog = catalog;
        this.serverUrl = serverUrl;
        this.realm = realm;
    }

    /** The matrix from Keycloak: one row per active APPLICATION or SUBMENU permission, except usermgmt. */
    public List<Map<String, Object>> readMatrix() {
        List<Permission> permissions = catalog.permissions().stream()
                .filter(KeycloakAccessAdminService::isManagedPermission)
                .toList();
        if (permissions.isEmpty()) {
            return List.of();
        }

        String uuid = catalog.clientUuid();
        Map<String, Set<String>> composites = new LinkedHashMap<>();
        for (String role : MATRIX_ROLES) {
            composites.put(role, compositeNames(role, uuid));
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Permission permission : permissions) {
            String key = permission.getPermissionKey();
            Map<String, String> roles = new LinkedHashMap<>();
            for (String role : MATRIX_ROLES) {
                Effect effect = effectOf(composites.get(role), key);
                roles.put(role, effect == null ? "NONE" : effect.name());
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", key);
            row.put("type", permission.getType().name());
            row.put("parentKey", permission.getParentKey());
            row.put("description", permission.getDescription());
            row.put("roles", roles);
            rows.add(row);
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("type")))
                .thenComparing(r -> (String) r.get("parentKey"), Comparator.nullsFirst(Comparator.naturalOrder()))
                .thenComparing(r -> String.valueOf(r.get("key"))));
        return rows;
    }

    /** True when the key is an active APPLICATION or SUBMENU permission in the catalog, other than usermgmt. */
    public boolean isManagedKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        return catalog.permissions().stream()
                .anyMatch(p -> key.equals(p.getPermissionKey()) && isManagedPermission(p));
    }

    /** The current cell for one role and key, or null when the role has no composite for it. */
    public Effect currentEffect(String role, String key) {
        requireMatrixRole(role);
        return effectOf(compositeNames(role, catalog.clientUuid()), key);
    }

    /**
     * Sets one matrix cell. allowed adds the perm:key composite and removes deny:key;
     * not allowed does the reverse. The catalog copy is dropped afterwards so the next read is fresh.
     */
    public void applyChange(String key, String role, boolean allowed) {
        requireMatrixRole(role);
        if (!isManagedKey(key)) {
            throw new IllegalArgumentException("Not a managed permission key: " + key);
        }
        try {
            String uuid = catalog.clientUuid();
            String allowName = ALLOW_PREFIX + key;
            String denyName = DENY_PREFIX + key;
            createClientRole(uuid, allowName);
            createClientRole(uuid, denyName);

            Set<String> current = compositeNames(role, uuid);
            String addName = allowed ? allowName : denyName;
            String removeName = allowed ? denyName : allowName;
            if (!current.contains(addName)) {
                addComposite(role, roleRef(uuid, addName));
            }
            if (current.contains(removeName)) {
                removeComposite(role, roleRef(uuid, removeName));
            }
        }
        finally {
            catalog.invalidate();
        }
    }

    private static boolean isManagedPermission(Permission permission) {
        if (!permission.isActive() || "usermgmt".equals(permission.getPermissionKey())) {
            return false;
        }
        return permission.getType() == PermissionType.APPLICATION || permission.getType() == PermissionType.SUBMENU;
    }

    private static void requireMatrixRole(String role) {
        if (!MATRIX_ROLES.contains(role)) {
            throw new IllegalArgumentException("Role cannot be changed on the access matrix: " + role);
        }
    }

    // DENY wins over ALLOW, the same as the evaluator. Null means neither composite is present.
    private static Effect effectOf(Set<String> names, String key) {
        if (names.contains(DENY_PREFIX + key)) {
            return Effect.DENY;
        }
        if (names.contains(ALLOW_PREFIX + key)) {
            return Effect.ALLOW;
        }
        return null;
    }

    private Set<String> compositeNames(String role, String uuid) {
        List<RoleRef> composites = read("/admin/realms/" + encode(realm) + "/roles/" + encode(role)
                        + "/composites/clients/" + encode(uuid),
                new ParameterizedTypeReference<List<RoleRef>>() {}, VIEW_RIGHT);
        Set<String> names = new HashSet<>();
        if (composites != null) {
            for (RoleRef ref : composites) {
                names.add(ref.name());
            }
        }
        return names;
    }

    private RoleRef roleRef(String uuid, String name) {
        return read(clientRolePath(uuid, name), new ParameterizedTypeReference<RoleRef>() {}, VIEW_RIGHT);
    }

    // A 409 means the role already exists, which is fine.
    private void createClientRole(String uuid, String name) {
        write(HttpMethod.POST, "/admin/realms/" + encode(realm) + "/clients/" + encode(uuid) + "/roles",
                Map.of("name", name), MANAGE_CLIENTS, true);
    }

    private void addComposite(String role, RoleRef ref) {
        write(HttpMethod.POST, compositesPath(role), List.of(ref), MANAGE_REALM, false);
    }

    private void removeComposite(String role, RoleRef ref) {
        write(HttpMethod.DELETE, compositesPath(role), List.of(ref), MANAGE_REALM, false);
    }

    private String compositesPath(String role) {
        return "/admin/realms/" + encode(realm) + "/roles/" + encode(role) + "/composites";
    }

    private String clientRolePath(String uuid, String name) {
        return "/admin/realms/" + encode(realm) + "/clients/" + encode(uuid) + "/roles/" + encode(name);
    }

    private <T> T read(String path, ParameterizedTypeReference<T> type, String right) {
        try {
            return restClient.get()
                    .uri(URI.create(serverUrl + path))
                    .header(HttpHeaders.AUTHORIZATION, bearer())
                    .retrieve()
                    .body(type);
        }
        catch (RestClientResponseException e) {
            throw failure("GET", path, e, right);
        }
    }

    private void write(HttpMethod method, String path, Object body, String right, boolean allowConflict) {
        try {
            RestClient.RequestBodySpec request = restClient.method(method)
                    .uri(URI.create(serverUrl + path))
                    .header(HttpHeaders.AUTHORIZATION, bearer());
            request.contentType(MediaType.APPLICATION_JSON).body(body);
            request.retrieve().toBodilessEntity();
        }
        catch (RestClientResponseException e) {
            if (allowConflict && e.getStatusCode().value() == HttpStatus.CONFLICT.value()) {
                return;
            }
            throw failure(method.name(), path, e, right);
        }
    }

    // The message names the status, the request and the probable missing right. It never holds a token.
    private static KeycloakRequestException failure(String method, String path, RestClientResponseException e, String right) {
        int status = e.getStatusCode().value();
        String message = "Keycloak returned HTTP " + status + " for " + method + " " + path;
        if (status == 401 || status == 403) {
            message += ". The service account probably lacks the realm-management role " + right
                    + " (or its token was rejected)";
        }
        return new KeycloakRequestException(message, status, e);
    }

    // Accessed on every call, so a rotated token is picked up. Never logged.
    private String bearer() {
        return "Bearer " + adminService.accessToken();
    }

    private static String encode(String value) {
        return KeycloakCatalogClient.encode(value);
    }

    /** A failed call to Keycloak on the access matrix. */
    public static final class KeycloakRequestException extends RuntimeException {
        private final int status;

        KeycloakRequestException(String message, int status, Throwable cause) {
            super(message, cause);
            this.status = status;
        }

        public int status() {
            return status;
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RoleRef(String id, String name) {}
}