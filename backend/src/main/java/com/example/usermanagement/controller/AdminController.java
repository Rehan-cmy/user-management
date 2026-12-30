package com.example.usermanagement.controller;

import com.example.usermanagement.permission.RequirePermission;
import com.example.usermanagement.repository.UserProfileRepository;
import com.example.usermanagement.service.KeycloakAdminService;
import jakarta.ws.rs.WebApplicationException;
import org.keycloak.representations.idm.UserRepresentation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminController {

    private static final Logger log = LoggerFactory.getLogger(AdminController.class);

    private final KeycloakAdminService keycloakAdminService;
    private final UserProfileRepository userProfileRepository;

    public AdminController(KeycloakAdminService keycloakAdminService,
                           UserProfileRepository userProfileRepository) {
        this.keycloakAdminService = keycloakAdminService;
        this.userProfileRepository = userProfileRepository;
    }

    @GetMapping("/users")
    @RequirePermission("api.admin.users.list")
    @Transactional(readOnly = true)
    public ResponseEntity<List<Map<String, Object>>> getAllUsers() {
        var profiles = userProfileRepository.findAll();
        var list = keycloakAdminService.getAllUsers().stream().map(u -> {
            var profile = profiles.stream()
                    .filter(p -> p.getKeycloakId().equals(u.getId()))
                    .findFirst().orElse(null);
            return Map.<String, Object>of(
                    "id", u.getId(),
                    "username", u.getUsername(),
                    "email", u.getEmail() != null ? u.getEmail() : "",
                    "firstName", u.getFirstName() != null ? u.getFirstName() : "",
                    "lastName", u.getLastName() != null ? u.getLastName() : "",
                    "enabled", u.isEnabled(),
                    "roles", keycloakAdminService.getUserRoles(u.getId()),
                    "companyName", profile != null && profile.getCompany() != null
                            ? profile.getCompany().getName() : "");
        }).toList();
        return ResponseEntity.ok(list);
    }

    @PutMapping("/users/{id}/status")
    @RequirePermission("api.admin.users.status")
    public ResponseEntity<?> setUserStatus(@AuthenticationPrincipal Jwt jwt,
                                          @PathVariable String id,
                                          @RequestParam boolean enabled) {
        String adminId = jwt != null ? jwt.getSubject() : null;

        if (!enabled && adminId != null && adminId.equals(id)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Cannot disable your own account"));
        }

        if (!enabled) {
            UserRepresentation target = keycloakAdminService.getAllUsers().stream()
                    .filter(u -> id.equals(u.getId()))
                    .findFirst().orElse(null);
            if (target != null && Boolean.TRUE.equals(target.isEnabled())
                    && keycloakAdminService.getUserRoles(id).contains("ADMIN")
                    && keycloakAdminService.countEnabledAdmins() <= 1) {
                return ResponseEntity.badRequest().body(Map.of("message", "Cannot disable the last enabled administrator"));
            }
        }

        keycloakAdminService.setUserStatus(id, enabled);
        if (!enabled) {
            try {
                keycloakAdminService.logoutUser(id);
            } catch (Exception e) {
                int status = -1;
                if (e instanceof WebApplicationException wae && wae.getResponse() != null) {
                    status = wae.getResponse().getStatus();
                }
                log.warn("Keycloak logout failed for user {}: status {}", id, status);
            }
        }
        log.info("Admin {} changed status of {} to {}", adminId, id, enabled);
        return ResponseEntity.ok().build();
    }

    @PutMapping("/users/{id}/role")
    @RequirePermission("api.admin.users.role")
    public ResponseEntity<?> setUserRole(@AuthenticationPrincipal Jwt jwt,
                                         @PathVariable String id,
                                         @RequestParam String role) {
        if (!role.equals("ADMIN") && !role.equals("EMPLOYER") && !role.equals("USER")) {
            return ResponseEntity.badRequest().build();
        }
        String adminId = jwt != null ? jwt.getSubject() : null;
        if (adminId != null && adminId.equals(id)) {
            return ResponseEntity.badRequest().body(Map.of("message", "Cannot change your own role"));
        }
        keycloakAdminService.setUserRole(id, role);
        userProfileRepository.findByKeycloakId(id).ifPresent(profile -> {
            profile.setRole(role);
            userProfileRepository.save(profile);
        });
        log.info("Admin {} changed role of {} to {}", adminId, id, role);
        return ResponseEntity.ok().build();
    }
}
