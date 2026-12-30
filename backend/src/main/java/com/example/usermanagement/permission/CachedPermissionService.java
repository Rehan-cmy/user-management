package com.example.usermanagement.permission;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
public class CachedPermissionService {

    private static final Logger log = LoggerFactory.getLogger(CachedPermissionService.class);
    private static final String KEY_PREFIX = "perm:user:";

    private final PermissionEvaluator permissionEvaluator;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final long ttlSeconds;
    private final String permissionSource;

    public CachedPermissionService(PermissionEvaluator permissionEvaluator,
                                   StringRedisTemplate redis,
                                   ObjectMapper objectMapper,
                                   @Value("${permission.cache.ttl-seconds:60}") long ttlSeconds,
                                   @Value("${permission.source:database}") String permissionSource) {
        this.permissionEvaluator = permissionEvaluator;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttlSeconds = ttlSeconds;
        this.permissionSource = permissionSource != null ? permissionSource.toLowerCase() : "database";
    }

    public Set<String> effectivePermissions(String userId, Set<String> roles) {
        boolean isKeycloakMode = "keycloak".equals(permissionSource);

        String cacheKey = isKeycloakMode ? null : buildCacheKey(userId, roles);

        if (cacheKey != null) {
            try {
                String cached = redis.opsForValue().get(cacheKey);
                if (cached != null) {
                    return objectMapper.readValue(cached, new TypeReference<Set<String>>() {});
                }
            } catch (Exception e) {
                log.warn("Redis lookup failed: [{}] {}", e.getClass().getName(), e.getMessage());
            }
        }

        Set<String> effective = permissionEvaluator.effectivePermissions(userId, roles);

        if (cacheKey != null) {
            try {
                String json = objectMapper.writeValueAsString(effective);
                redis.opsForValue().set(cacheKey, json, ttlSeconds, TimeUnit.SECONDS);
            } catch (Exception e) {
                log.warn("Redis save failed: [{}] {}", e.getClass().getName(), e.getMessage());
            }
        }

        return effective;
    }

    public boolean isAllowed(String userId, Set<String> roles, String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        return effectivePermissions(userId, roles).contains(key);
    }

    public void evictUser(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }
        scanAndDelete(KEY_PREFIX + userId + ":*");
    }

    public void evictAll() {
        scanAndDelete(KEY_PREFIX + "*");
    }

    private void scanAndDelete(String pattern) {
        try {
            redis.execute((connection) -> {
                ScanOptions options = ScanOptions.scanOptions().match(pattern).count(100).build();
                Cursor<byte[]> cursor = connection.keyCommands().scan(options);
                List<byte[]> keysToDelete = new ArrayList<>();
                while (cursor.hasNext()) {
                    keysToDelete.add(cursor.next());
                    if (keysToDelete.size() >= 100) {
                        connection.keyCommands().del(keysToDelete.toArray(new byte[0][]));
                        keysToDelete.clear();
                    }
                }
                if (!keysToDelete.isEmpty()) {
                    connection.keyCommands().del(keysToDelete.toArray(new byte[0][]));
                }
                return null;
            }, true);
        } catch (Exception e) {
            log.warn("Redis scan/delete failed: [{}] {}", e.getClass().getName(), e.getMessage());
        }
    }

    private String buildCacheKey(String userId, Set<String> roles) {
        if (userId == null || userId.isBlank()) {
            return null;
        }
        List<String> sortedRoles = roles == null ? Collections.emptyList() :
                roles.stream()
                        .filter(Objects::nonNull)
                        .map(String::toUpperCase)
                        .sorted()
                        .collect(Collectors.toList());

        String roleString = String.join(",", sortedRoles);
        String roleHash = hashString(roleString);

        return KEY_PREFIX + userId + ":" + roleHash;
    }

    private String hashString(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) { // short hash (8 hex chars)
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
