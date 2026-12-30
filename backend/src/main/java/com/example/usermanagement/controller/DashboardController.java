package com.example.usermanagement.controller;

import com.example.usermanagement.model.Product;
import com.example.usermanagement.permission.RequirePermission;
import com.example.usermanagement.service.KeycloakAdminService;
import com.example.usermanagement.service.ProductService;
import com.example.usermanagement.service.RedisInfoService;
import com.example.usermanagement.service.StatsService;
import org.springframework.cache.CacheManager;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
@PreAuthorize("hasRole('ADMIN')")
public class DashboardController {

    private final ProductService products;
    private final StatsService stats;
    private final KeycloakAdminService keycloakAdminService;
    private final RedisInfoService redisInfoService;
    private final CacheManager cacheManager;

    public DashboardController(ProductService products, StatsService stats,
                               KeycloakAdminService keycloakAdminService, RedisInfoService redisInfoService,
                               CacheManager cacheManager) {
        this.products = products;
        this.stats = stats;
        this.keycloakAdminService = keycloakAdminService;
        this.redisInfoService = redisInfoService;
        this.cacheManager = cacheManager;
    }

    @GetMapping("/product/{id}")
    @RequirePermission("api.dashboard.product")
    public Product product(@PathVariable int id) throws InterruptedException {
        long start = System.currentTimeMillis();
        Product product = products.getProduct(id);
        stats.record(System.currentTimeMillis() - start);
        return product;
    }

    @GetMapping("/stats")
    @RequirePermission("api.dashboard.stats")
    public StatsService.Stats stats() {
        return stats.snapshot();
    }

    @GetMapping("/users-summary")
    @RequirePermission("api.dashboard.users-summary")
    public Map<String, Object> usersSummary() {
        return keycloakAdminService.usersSummary();
    }

    @GetMapping("/redis-info")
    @RequirePermission("api.dashboard.redis-info")
    public Map<String, Object> redisInfo() {
        return redisInfoService.info();
    }

    @DeleteMapping("/cache")
    @RequirePermission("api.dashboard.cache-clear")
    public String clearCache() {
        cacheManager.getCache("products").clear();
        return "cache cleared";
    }
}
