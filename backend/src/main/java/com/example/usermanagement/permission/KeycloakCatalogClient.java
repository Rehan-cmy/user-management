package com.example.usermanagement.permission;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import com.example.usermanagement.service.KeycloakAdminService;

import java.net.URI;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Reads the permission catalog from the access-catalog client in Keycloak.
 * Every client role named perm:&lt;key&gt; is one permission; its attributes hold the rest.
 * The catalog is kept in memory for permission.catalog.ttl-seconds.
 */
@Component
@ConditionalOnProperty(name = "permission.source", havingValue = "keycloak")
public class KeycloakCatalogClient {

    private static final Logger log = LoggerFactory.getLogger(KeycloakCatalogClient.class);
    private static final String ROLE_PREFIX = "perm:";
    private static final int ROLE_LIST_MAX = 1000;

    private final RestClient restClient;
    private final KeycloakAdminService adminService;
    private final String serverUrl;
    private final String realm;
    private final String catalogClientId;
    private final long ttlNanos;
    private final LongSupplier nanoTime;

    private boolean started;
    private long nextRefreshAt;
    private String clientUuid;
    private List<Permission> lastGood;

    @Autowired
    public KeycloakCatalogClient(RestClient.Builder restClientBuilder,
                                 KeycloakAdminService adminService,
                                 @Value("${keycloak.auth-server-url}") String serverUrl,
                                 @Value("${keycloak.realm}") String realm,
                                 @Value("${permission.catalog.client-id:access-catalog}") String catalogClientId,
                                 @Value("${permission.catalog.ttl-seconds:60}") long ttlSeconds) {
        this(restClientBuilder, adminService, serverUrl, realm, catalogClientId, ttlSeconds, System::nanoTime);
    }

    KeycloakCatalogClient(RestClient.Builder restClientBuilder,
                          KeycloakAdminService adminService,
                          String serverUrl,
                          String realm,
                          String catalogClientId,
                          long ttlSeconds,
                          LongSupplier nanoTime) {
        this.restClient = restClientBuilder.build();
        this.adminService = adminService;
        this.serverUrl = serverUrl;
        this.realm = realm;
        this.catalogClientId = catalogClientId;
        this.ttlNanos = ttlSeconds * 1_000_000_000L;
        this.nanoTime = nanoTime;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void loadAtStartup() {
        permissions();
    }

    /**
     * The current catalog. Reloads from Keycloak when the TTL has passed.
     * A failed reload keeps the last good copy. With no copy yet, the result is empty (everything denied).
     */
    public synchronized List<Permission> permissions() {
        long now = nanoTime.getAsLong();
        if (!started || now - nextRefreshAt >= 0) {
            refresh(now);
        }
        return lastGood == null ? List.of() : lastGood;
    }

    /** Drops the in-memory copy so the next read reloads from Keycloak. Used after an access change. */
    public synchronized void invalidate() {
        started = false;
    }

    private void refresh(long now) {
        started = true;
        nextRefreshAt = now + ttlNanos;
        try {
            List<Permission> loaded = loadFromKeycloak();
            lastGood = List.copyOf(loaded);
            log.info("Catalog loaded from Keycloak: {} permissions", loaded.size());
        }
        catch (CatalogRequestException e) {
            clientUuid = null;
            logFailure(e);
        }
        catch (ResourceAccessException e) {
            clientUuid = null;
            logUnavailable("Keycloak could not be reached (" + e.getClass().getSimpleName() + ")");
        }
        catch (RuntimeException e) {
            clientUuid = null;
            logUnavailable("reading the catalog failed (" + e.getClass().getSimpleName() + "): " + e.getMessage());
        }
    }

    private void logFailure(CatalogRequestException e) {
        int status = e.status();
        if (status == 401 || status == 403) {
            logUnavailable("Keycloak returned HTTP " + status + " for " + e.path() + ". "
                    + "The service account probably lacks the realm-management role view-clients "
                    + "(or its token was rejected)");
        }
        else {
            logUnavailable("Keycloak returned HTTP " + status + " for " + e.path());
        }
    }

    private void logUnavailable(String reason) {
        if (lastGood == null) {
            log.warn("Permission catalog not loaded: {}. No catalog yet, so every permission is denied until a load succeeds.", reason);
        }
        else {
            log.warn("Permission catalog not refreshed: {}. Keeping the last good catalog ({} permissions).", reason, lastGood.size());
        }
    }

    private List<Permission> loadFromKeycloak() {
        String uuid = clientUuid();
        List<RoleDto> roles = get("/admin/realms/" + encode(realm) + "/clients/" + encode(uuid)
                + "/roles?first=0&max=" + ROLE_LIST_MAX + "&briefRepresentation=false",
                new ParameterizedTypeReference<List<RoleDto>>() {});
        if (roles == null) roles = List.of();
        if (roles.size() >= ROLE_LIST_MAX) {
            throw new IllegalStateException("the client has " + ROLE_LIST_MAX + " or more roles; the list may be truncated");
        }

        ArrayList<Permission> permissions = new ArrayList<>();
        for (RoleDto role : roles) {
            if (role.name() == null || !role.name().startsWith(ROLE_PREFIX)) continue;
            Map<String, List<String>> attributes = role.attributes();
            if (attributes == null || attributes.isEmpty()) {
                RoleDto single = get(roleUrl(uuid, role.name()), new ParameterizedTypeReference<RoleDto>() {});
                attributes = single == null ? null : single.attributes();
                if (single != null && attributes == null) attributes = Map.of();
            }
            Permission permission = toPermission(role.name(), role.description(), attributes == null ? Map.of() : attributes);
            if (permission != null) permissions.add(permission);
        }
        return permissions;
    }

    synchronized String clientUuid() {
        if (clientUuid == null) {
            List<ClientDto> clients = get("/admin/realms/" + encode(realm) + "/clients?clientId=" + encode(catalogClientId),
                    new ParameterizedTypeReference<List<ClientDto>>() {});
            if (clients == null) clients = List.of();
            clientUuid = clients.stream()
                    .filter(c -> catalogClientId.equals(c.clientId()))
                    .map(ClientDto::id)
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("client '" + catalogClientId + "' not found in realm " + realm));
        }
        return clientUuid;
    }

    private String roleUrl(String uuid, String roleName) {
        return "/admin/realms/" + encode(realm) + "/clients/" + encode(uuid) + "/roles/" + encode(roleName);
    }

    private <T> T get(String path, ParameterizedTypeReference<T> type) {
        try {
            return restClient.get()
                    .uri(URI.create(serverUrl + path))
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminService.accessToken())
                    .retrieve()
                    .body(type);
        }
        catch (RestClientResponseException e) {
            // Keeps the request path with the status for the WARN. The token and headers are never included.
            throw new CatalogRequestException(path, e.getStatusCode().value(), e);
        }
    }

    // Role names contain a colon, so every name in a path is URL-encoded.
    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String first(Map<String, List<String>> attributes, String name) {
        List<String> values = attributes.get(name);
        return (values == null || values.isEmpty()) ? null : values.get(0);
    }

    private Permission toPermission(String roleName, String roleDescription, Map<String, List<String>> attributes) {
        String key = roleName.substring(ROLE_PREFIX.length());
        if (key.isBlank()) return null;

        PermissionType type;
        try {
            type = PermissionType.valueOf(first(attributes, "type"));
        }
        catch (RuntimeException e) {
            log.warn("Catalog role {} has no valid type attribute and is skipped", roleName);
            return null;
        }

        String parent = first(attributes, "parentKey");
        String description = first(attributes, "description");

        Permission permission = new Permission();
        permission.setPermissionKey(key);
        permission.setType(type);
        permission.setParentKey(parent == null || parent.isBlank() ? null : parent);
        permission.setDescription(description != null ? description : (roleDescription != null ? roleDescription : ""));
        permission.setUserGrantRequired(Boolean.parseBoolean(first(attributes, "userGrantRequired")));
        // A missing active attribute means inactive, so the permission stays denied.
        permission.setActive(Boolean.parseBoolean(first(attributes, "active")));
        return permission;
    }

    /** An HTTP error from Keycloak, with the request path (no token, no headers) for the log. */
    static final class CatalogRequestException extends RuntimeException {
        private final String path;
        private final int status;

        CatalogRequestException(String path, int status, Throwable cause) {
            super("HTTP " + status + " for " + path, cause);
            this.path = path;
            this.status = status;
        }

        String path() { return path; }

        int status() { return status; }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ClientDto(String id, String clientId) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record RoleDto(String name, String description, Map<String, List<String>> attributes) {}
}