package com.example.usermanagement.service;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisServerCommands;

import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class RedisInfoServiceTest {

    private final RedisConnectionFactory factory = mock(RedisConnectionFactory.class);
    private final RedisConnection connection = mock(RedisConnection.class);
    private final RedisServerCommands commands = mock(RedisServerCommands.class);
    private final RedisInfoService service = new RedisInfoService(factory);

    private void givenStats(String hits, String misses, String memory, long keys) {
        Properties props = new Properties();
        // null means the key is absent from INFO, which Properties.setProperty cannot express.
        if (hits != null) props.setProperty("keyspace_hits", hits);
        if (misses != null) props.setProperty("keyspace_misses", misses);
        if (memory != null) props.setProperty("used_memory_human", memory);
        when(factory.getConnection()).thenReturn(connection);
        when(connection.serverCommands()).thenReturn(commands);
        when(commands.info()).thenReturn(props);
        when(commands.dbSize()).thenReturn(keys);
    }

    @Test
    void readsHitsMissesMemoryAndKeyCount() {
        givenStats("90", "10", "1.20M", 7L);

        Map<String, Object> info = service.info();

        assertThat(info).containsEntry("hits", 90L).containsEntry("misses", 10L)
                .containsEntry("hitRatePercent", 90.0d).containsEntry("memory", "1.20M")
                .containsEntry("keys", 7L);
        verify(connection).close();
    }

    @Test
    void reportsZeroRateBeforeAnythingIsCached() {
        givenStats("0", "0", "0B", 0L);

        assertThat(service.info()).containsEntry("hitRatePercent", 0.0d);
    }

    @Test
    void treatsMissingCountersAsZero() {
        givenStats(null, null, null, 0L);

        Map<String, Object> info = service.info();

        assertThat(info).containsEntry("hits", 0L).containsEntry("misses", 0L).containsEntry("memory", "");
    }
}