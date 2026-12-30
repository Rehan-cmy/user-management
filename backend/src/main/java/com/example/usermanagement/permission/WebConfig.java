package com.example.usermanagement.permission;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final CachedPermissionService cachedPermissionService;

    public WebConfig(CachedPermissionService cachedPermissionService) {
        this.cachedPermissionService = cachedPermissionService;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new PermissionInterceptor(cachedPermissionService))
                .addPathPatterns("/api/**");
    }
}
