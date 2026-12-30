package com.example.usermanagement.permission;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
@Primary
@ConditionalOnProperty(name = "permission.source", havingValue = "database", matchIfMissing = true)
public class CachedPermissionProvider implements PermissionProvider {

    private static final Logger log = LoggerFactory.getLogger(CachedPermissionProvider.class);
    private static final String KEY_PREFIX = "perm:user:";

    private final LocalPermissionProvider local;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final long ttlSeconds;

    public CachedPermissionProvider(LocalPermissionProvider local,
                                   StringRedisTemplate redis,
                                   ObjectMapper objectMapper,
                                   @Value("${permission.cache.ttl-seconds:60}") long ttlSeconds) {
        this.local = local;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttlSeconds = ttlSeconds;
    }

    @Override
    public List<Permission> findAllActivePermissions() {
        return local.findAllActivePermissions();
    }

    @Override
    public List<RolePermission> findRoleRules(Collection<String> roleNames) {
        return local.findRoleRules(roleNames);
    }

    @Override
    public List<UserPermission> findUserRules(String keycloakUserId) {
        if (keycloakUserId == null || keycloakUserId.isBlank()) {
            return local.findUserRules(keycloakUserId);
        }
        String key = KEY_PREFIX + keycloakUserId;
        // Try Redis first
        String cached = null;
        try {
            cached = redis.opsForValue().get(key);
        } catch (Exception e) {
            log.warn("Redis unavailable for permission lookup: {}", e.getMessage());
            cached = null; // force DB fallback
        }
        if (cached != null) {
            try {
                log.debug("Cache hit for sub={}", keycloakUserId);
                return objectMapper.readValue(cached, new TypeReference<List<UserPermission>>() {});
            } catch (Exception e) {
                log.warn("Cached permission data unreadable, using database: {}", e.getMessage());
                try {
                    redis.delete(key);
                } catch (Exception ignored) {
                    // best-effort cleanup
                }
            }
        } else {
            log.debug("Cache miss for sub={}", keycloakUserId);
        }
        // Cache miss or Redis/JSON failure: go to database (let DB exceptions propagate)
        List<UserPermission> result = local.findUserRules(keycloakUserId);
        // Store result with TTL (Redis failure here is non-fatal)
        try {
            String json = objectMapper.writeValueAsString(result);
            redis.opsForValue().set(key, json, ttlSeconds, TimeUnit.SECONDS);
        } catch (Exception e) {
            log.warn("Redis unavailable for permission caching: {}", e.getMessage());
        }
        return result;
    }

    public void evict(String sub) {
        if (sub == null || sub.isBlank()) return;
        try {
            redis.delete(KEY_PREFIX + sub);
        } catch (Exception e) {
            log.warn("Redis unavailable for permission eviction: {}", e.getMessage());
        }
    }
}
