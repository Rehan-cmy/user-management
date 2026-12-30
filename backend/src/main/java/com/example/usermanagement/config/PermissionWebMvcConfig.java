package com.example.usermanagement.config;

import com.example.usermanagement.permission.CachedPermissionService;
import com.example.usermanagement.permission.PermissionInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class PermissionWebMvcConfig implements WebMvcConfigurer {
    private final CachedPermissionService cachedPermissionService;

    public PermissionWebMvcConfig(CachedPermissionService cachedPermissionService) {
        this.cachedPermissionService = cachedPermissionService;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionInterceptor(cachedPermissionService))
                .addPathPatterns("/api/**");
    }
}
