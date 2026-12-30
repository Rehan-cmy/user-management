package com.example.usermanagement.permission;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/permissions")
public class PermissionController {

    private static final Logger log = LoggerFactory.getLogger(PermissionController.class);

    private final CachedPermissionService cachedPermissionService;

    public PermissionController(CachedPermissionService cachedPermissionService) {
        this.cachedPermissionService = cachedPermissionService;
    }

    @GetMapping("/me")
    public ResponseEntity<?> getMyPermissions(@AuthenticationPrincipal Jwt jwt) {
        try {
            String userId = jwt != null ? jwt.getSubject() : null;

            Set<String> roles = new HashSet<>();
            if (jwt != null) {
                Map<String, Object> realmAccess = jwt.getClaimAsMap("realm_access");
                if (realmAccess != null && realmAccess.get("roles") instanceof Collection<?> rawRoles) {
                    for (Object roleObj : rawRoles) {
                        if (roleObj != null) {
                            roles.add(roleObj.toString().toUpperCase());
                        }
                    }
                }
            }

            Set<String> effective = cachedPermissionService.effectivePermissions(userId, roles);

            List<String> sortedPermissions = new ArrayList<>(effective);
            Collections.sort(sortedPermissions);

            List<String> sortedRoles = new ArrayList<>(roles);
            Collections.sort(sortedRoles);

            Map<String, Object> response = new LinkedHashMap<>();
            response.put("userId", userId != null ? userId : "");
            response.put("roles", sortedRoles);
            response.put("permissions", sortedPermissions);

            return ResponseEntity.ok(response);
        } catch (Exception e) {
            log.error("Failed to compute effective permissions: [{}] {}", e.getClass().getName(), e.getMessage());
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Access denied"));
        }
    }
}
