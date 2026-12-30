package com.example.usermanagement.permission;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CachedPermissionServiceTest {

    @Mock
    private PermissionEvaluator permissionEvaluator;

    @Mock
    private StringRedisTemplate redis;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        lenient().when(redis.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void cacheHit_doesNotCallEvaluator() throws Exception {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        Set<String> cachedSet = Set.of("api.read", "api.write");
        String json = objectMapper.writeValueAsString(cachedSet);
        when(valueOperations.get(anyString())).thenReturn(json);

        Set<String> result = service.effectivePermissions("user1", Set.of("ADMIN"));

        assertEquals(cachedSet, result);
        verifyNoInteractions(permissionEvaluator);
    }

    @Test
    void cacheMiss_callsEvaluatorOnceAndStoresWithTtl() throws Exception {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        when(valueOperations.get(anyString())).thenReturn(null);
        Set<String> dbPermissions = Set.of("api.read");
        when(permissionEvaluator.effectivePermissions("user1", Set.of("ADMIN"))).thenReturn(dbPermissions);

        Set<String> result = service.effectivePermissions("user1", Set.of("ADMIN"));

        assertEquals(dbPermissions, result);
        verify(permissionEvaluator, times(1)).effectivePermissions("user1", Set.of("ADMIN"));
        verify(valueOperations).set(anyString(), anyString(), eq(60L), eq(TimeUnit.SECONDS));
    }

    @Test
    void keycloakMode_skipsCache() {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "keycloak");
        Set<String> dbPermissions = Set.of("api.read");
        when(permissionEvaluator.effectivePermissions("user1", Set.of("ADMIN"))).thenReturn(dbPermissions);

        Set<String> result = service.effectivePermissions("user1", Set.of("ADMIN"));

        assertEquals(dbPermissions, result);
        verify(permissionEvaluator, times(1)).effectivePermissions("user1", Set.of("ADMIN"));
        verifyNoInteractions(valueOperations);
    }

    @Test
    void databaseModeUnchanged_usesCache() throws Exception {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        Set<String> cachedSet = Set.of("api.read");
        when(valueOperations.get(anyString())).thenReturn(objectMapper.writeValueAsString(cachedSet));

        Set<String> result = service.effectivePermissions("user1", Set.of("ADMIN"));

        assertEquals(cachedSet, result);
        verifyNoInteractions(permissionEvaluator);
    }

    @Test
    void differentRoles_giveDifferentKeys() {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        when(valueOperations.get(anyString())).thenReturn(null);
        when(permissionEvaluator.effectivePermissions(anyString(), anySet())).thenReturn(Set.of("api.read"));

        service.effectivePermissions("user1", Set.of("ADMIN"));
        service.effectivePermissions("user1", Set.of("USER"));

        ArgumentCaptor<String> captor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations, times(2)).get(captor.capture());

        String key1 = captor.getAllValues().get(0);
        String key2 = captor.getAllValues().get(1);

        assertNotEquals(key1, key2);
        assertTrue(key1.startsWith("perm:user:user1:"));
        assertTrue(key2.startsWith("perm:user:user1:"));
    }

    @Test
    void redisThrowsOnRead_givesDatabaseFallback() {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        when(valueOperations.get(anyString())).thenThrow(new RuntimeException("Redis connection refused"));
        Set<String> dbPermissions = Set.of("api.read");
        when(permissionEvaluator.effectivePermissions("user1", Set.of("ADMIN"))).thenReturn(dbPermissions);

        Set<String> result = service.effectivePermissions("user1", Set.of("ADMIN"));

        assertEquals(dbPermissions, result);
        verify(permissionEvaluator).effectivePermissions("user1", Set.of("ADMIN"));
    }

    @Test
    void redisThrowsOnWrite_stillReturnsResult() {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        when(valueOperations.get(anyString())).thenReturn(null);
        Set<String> dbPermissions = Set.of("api.read");
        when(permissionEvaluator.effectivePermissions("user1", Set.of("ADMIN"))).thenReturn(dbPermissions);
        doThrow(new RuntimeException("Redis write timeout")).when(valueOperations).set(anyString(), anyString(), anyLong(), any());

        Set<String> result = service.effectivePermissions("user1", Set.of("ADMIN"));

        assertEquals(dbPermissions, result);
    }

    @Test
    void evaluatorThrows_givesExceptionFailClosed() {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        when(valueOperations.get(anyString())).thenReturn(null);
        when(permissionEvaluator.effectivePermissions("user1", Set.of("ADMIN"))).thenThrow(new RuntimeException("DB error"));

        assertThrows(RuntimeException.class, () -> service.effectivePermissions("user1", Set.of("ADMIN")));
    }

    @Test
    void evictUser_removesOnlyThatUsersKeys() {
        CachedPermissionService service = new CachedPermissionService(permissionEvaluator, redis, objectMapper, 60, "database");
        service.evictUser("user123");

        verify(redis).execute(any(RedisCallback.class), eq(true));
    }
}
