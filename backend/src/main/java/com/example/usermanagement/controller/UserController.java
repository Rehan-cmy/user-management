package com.example.usermanagement.controller;

import com.example.usermanagement.model.UserProfile;
import com.example.usermanagement.permission.RequirePermission;
import com.example.usermanagement.service.UserService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
@PreAuthorize("hasAnyRole('USER', 'EMPLOYER', 'ADMIN')")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    @RequirePermission("api.users.me.read")
    public ResponseEntity<UserProfile> getMyProfile(@AuthenticationPrincipal Jwt jwt) {
        UserProfile profile = userService.getOrCreateProfile(jwt);
        return ResponseEntity.ok(profile);
    }

    @PutMapping("/me")
    @RequirePermission("api.users.me.update")
    public ResponseEntity<UserProfile> updateMyProfile(@AuthenticationPrincipal Jwt jwt, @RequestBody UserProfile updated) {
        UserProfile profile = userService.updateProfile(jwt.getSubject(), updated);
        return ResponseEntity.ok(profile);
    }

    // Finishes the Keycloak registration: role came from the frontend form, not Keycloak.
    // ADMIN is rejected in UserService, which is the single place that check lives.
    @PostMapping("/me/registration")
    public ResponseEntity<?> completeRegistration(
            @AuthenticationPrincipal Jwt jwt, @RequestBody RegistrationRequest request) {
        try {
            UserProfile profile = userService.completeRegistration(
                    jwt.getSubject(),
                    request.role(),
                    request.companyName());
            return ResponseEntity.ok(profile);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(new Message(e.getMessage()));
        } catch (org.springframework.web.server.ResponseStatusException e) {
            return ResponseEntity.status(e.getStatusCode()).body(new Message(e.getReason()));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(404).body(new Message(e.getMessage()));
        }
    }

    public record RegistrationRequest(String role, String companyName) {}
    public record Message(String message) {}
}
