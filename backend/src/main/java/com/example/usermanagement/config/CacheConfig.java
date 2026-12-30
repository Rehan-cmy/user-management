package com.example.usermanagement.config;

import org.springframework.boot.autoconfigure.cache.RedisCacheManagerBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;

import java.time.Duration;

@Configuration
public class CacheConfig {

    // Scoped to this cache only: a global spring.cache.redis.time-to-live would also start
    // expiring the "products" cache, which currently has no TTL.
    @Bean
    public RedisCacheManagerBuilderCustomizer usersSummaryTtl() {
        return builder -> builder.withCacheConfiguration("usersSummary",
                RedisCacheConfiguration.defaultCacheConfig().entryTtl(Duration.ofSeconds(60)));
    }
}