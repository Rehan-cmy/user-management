package com.example.usermanagement.permission;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.quality.Strictness;
import org.mockito.junit.jupiter.MockitoSettings;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CachedPermissionProviderTest {
    @org.junit.jupiter.api.BeforeEach
    void setUp() {
        provider = new CachedPermissionProvider(local, redis, objectMapper, 60);
    }
    @Mock private LocalPermissionProvider local;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> valueOps;
    private ObjectMapper objectMapper = new ObjectMapper();
    private CachedPermissionProvider provider;
    private UserPermission makeUserPermission(String userId, String permKey, Effect effect) {
        UserPermission up = new UserPermission();
        up.setKeycloakUserId(userId);
        up.setPermissionKey(permKey);
        up.setEffect(effect);
        return up;
    }
    // (a) cache hit: database NOT called
    @Test
    void cacheHit_databaseNotCalled() throws Exception {
        UserPermission up = makeUserPermission("user-1", "test.perm", Effect.DENY);
        String json = objectMapper.writeValueAsString(List.of(up));
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("perm:user:user-1")).thenReturn(json);
        List<UserPermission> result = provider.findUserRules("user-1");
        assertEquals(1, result.size());
        assertEquals("user-1", result.get(0).getKeycloakUserId());
        verifyNoInteractions(local);
    }
    // (b) cache miss: database called once, result stored with 60s TTL
    @Test
    void cacheMiss_databaseCalledOnceAndStored() throws Exception {
        UserPermission up = makeUserPermission("user-1", "test.perm", Effect.ALLOW);
        List<UserPermission> dbResult = List.of(up);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("perm:user:user-1")).thenReturn(null);
        when(local.findUserRules("user-1")).thenReturn(dbResult);
        List<UserPermission> result = provider.findUserRules("user-1");
        assertEquals(1, result.size());
        verify(local, times(1)).findUserRules("user-1");
        verify(valueOps).set(eq("perm:user:user-1"), anyString(), eq(60L), any());
    }
    // (c) Redis read throws: falls back to database, returns its result
    @Test
    void redisReadThrows_fallsBackToDatabase() throws Exception {
        UserPermission up = makeUserPermission("user-1", "test.perm", Effect.ALLOW);
        List<UserPermission> dbResult = List.of(up);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("perm:user:user-1")).thenThrow(new RuntimeException("Redis down"));
        when(local.findUserRules("user-1")).thenReturn(dbResult);
        List<UserPermission> result = provider.findUserRules("user-1");
        assertEquals(1, result.size());
        verify(local).findUserRules("user-1");
    }
    // (d) database throws: exception propagates
    @Test
    void databaseThrows_exceptionPropagates() {
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("perm:user:user-1")).thenReturn(null);
        when(local.findUserRules("user-1")).thenThrow(new RuntimeException("DB down"));
        assertThrows(RuntimeException.class, () -> provider.findUserRules("user-1"));
    }
    // (e) evict: deletes key perm:user:<sub>
    @Test
    void evict_deletesCorrectKey() {
        provider.evict("user-1");
        verify(redis).delete("perm:user:user-1");
    }
    @Test
    void badJsonInRedis_fallsBackAndDeletesKey() throws Exception {
        UserPermission up = makeUserPermission("user-1", "test.perm", Effect.ALLOW);
        List<UserPermission> dbResult = List.of(up);
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get("perm:user:user-1")).thenReturn("this is not json");
        when(local.findUserRules("user-1")).thenReturn(dbResult);
        List<UserPermission> result = provider.findUserRules("user-1");
        assertEquals(1, result.size());
        assertEquals("test.perm", result.get(0).getPermissionKey());
        verify(local, times(1)).findUserRules("user-1");
        verify(redis).delete("perm:user:user-1");
    }
    @Test
    void roundTrip_serializeDeserialize() throws Exception {
        UserPermission original = makeUserPermission("user-1", "test.perm", Effect.DENY);
        List<UserPermission> dbResult = List.of(original);
        // In-memory Redis mock
        Map<String, String> store = new HashMap<>();
        when(redis.opsForValue()).thenReturn(valueOps);
        when(valueOps.get(anyString())).thenAnswer(inv -> store.get(inv.getArgument(0)));
        doAnswer(inv -> { store.put(inv.getArgument(0), inv.getArgument(1)); return null; })
                .when(valueOps).set(anyString(), anyString(), anyLong(), any());
        when(local.findUserRules("user-1")).thenReturn(dbResult);
        // First call: cache miss -> DB -> store in Redis
        List<UserPermission> first = provider.findUserRules("user-1");
        assertEquals(1, first.size());
        // Second call: cache hit -> read from Redis
        List<UserPermission> second = provider.findUserRules("user-1");
        assertEquals(1, second.size());
        assertEquals(Effect.DENY, second.get(0).getEffect());
        assertEquals("user-1", second.get(0).getKeycloakUserId());
        assertEquals("test.perm", second.get(0).getPermissionKey());
        verify(local, times(1)).findUserRules("user-1");
    }
    // evict with null/blank does nothing
    @Test
    void evict_nullOrBlank_doesNothing() {
        provider.evict(null);
        provider.evict("");
        provider.evict("   ");
        verifyNoInteractions(redis);
    }
    // null userId returns from local directly
    @Test
    void nullUserId_delegatesToLocal() {
        List<UserPermission> dbResult = List.of(makeUserPermission(null, "test.perm", Effect.ALLOW));
        when(local.findUserRules(null)).thenReturn(dbResult);
        List<UserPermission> result = provider.findUserRules(null);
        assertEquals(1, result.size());
        verifyNoInteractions(redis);
        verify(local).findUserRules(null);
    }
}