package com.example.usermanagement.permission;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class PermissionInterceptor implements HandlerInterceptor {
    private static final Logger log = LoggerFactory.getLogger(PermissionInterceptor.class);
    private final CachedPermissionService cachedPermissionService;

    public PermissionInterceptor(CachedPermissionService cachedPermissionService) {
        this.cachedPermissionService = cachedPermissionService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }
        RequirePermission annotation = handlerMethod.getMethodAnnotation(RequirePermission.class);
        if (annotation == null) {
            annotation = handlerMethod.getBeanType().getAnnotation(RequirePermission.class);
        }
        if (annotation == null) {
            return true;
        }
        String permissionKey = annotation.value();

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (!(auth != null && auth.getPrincipal() instanceof Jwt jwt)) {
            writeJson(response, 401, "Unauthorized");
            return false;
        }

        String userId = jwt.getClaimAsString("sub");
        Set<String> roles = new HashSet<>();
        Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess != null && realmAccess.get("roles") instanceof Collection<?> rawRoles) {
            for (Object roleObj : rawRoles) {
                if (roleObj != null) {
                    roles.add(roleObj.toString().toUpperCase());
                }
            }
        }

        try {
            if (!cachedPermissionService.isAllowed(userId, roles, permissionKey)) {
                log.warn("Permission denied: userId={}, permissionKey={}, path={}", userId, permissionKey, request.getRequestURI());
                writeJson(response, 403, "Forbidden");
                return false;
            }
        } catch (Exception e) {
            log.error("Permission evaluation failed: {} - {}", e.getClass().getName(), e.getMessage());
            writeJson(response, 403, "Forbidden");
            return false;
        }
        return true;
    }

    private void writeJson(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"error\":\"" + message + "\"}");
    }
}
