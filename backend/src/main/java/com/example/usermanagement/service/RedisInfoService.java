package com.example.usermanagement.service;

import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

@Service
public class RedisInfoService {

    private final RedisConnectionFactory connectionFactory;

    public RedisInfoService(RedisConnectionFactory connectionFactory) {
        this.connectionFactory = connectionFactory;
    }

    public Map<String, Object> info() {
        try (var connection = connectionFactory.getConnection()) {
            Properties stats = connection.serverCommands().info();
            long hits = parseLong(stats.getProperty("keyspace_hits"));
            long misses = parseLong(stats.getProperty("keyspace_misses"));

            Map<String, Object> info = new LinkedHashMap<>();
            info.put("hits", hits);
            info.put("misses", misses);
            info.put("hitRatePercent", hitRate(hits, misses));
            info.put("memory", stats.getProperty("used_memory_human", ""));
            info.put("keys", connection.serverCommands().dbSize());
            return info;
        }
    }

    // No hits and no misses means nothing has been cached yet, not a 100% hit rate.
    private static double hitRate(long hits, long misses) {
        long total = hits + misses;
        return total == 0 ? 0d : Math.round(hits * 10000d / total) / 100d;
    }

    private static long parseLong(String value) {
        return value == null || value.isBlank() ? 0L : Long.parseLong(value.trim());
    }
}