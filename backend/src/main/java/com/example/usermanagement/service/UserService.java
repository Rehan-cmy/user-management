package com.example.usermanagement.service;

import com.example.usermanagement.model.Company;
import com.example.usermanagement.model.UserProfile;
import com.example.usermanagement.repository.CompanyRepository;
import com.example.usermanagement.repository.UserProfileRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class UserService {

    private final UserProfileRepository userProfileRepository;
    private final CompanyRepository companyRepository;
    private final KeycloakAdminService keycloakAdminService;

    public UserService(UserProfileRepository userProfileRepository,
                       CompanyRepository companyRepository,
                       KeycloakAdminService keycloakAdminService) {
        this.userProfileRepository = userProfileRepository;
        this.companyRepository = companyRepository;
        this.keycloakAdminService = keycloakAdminService;
    }

    // Called right after Keycloak's registration form, which assigns no role of its own.
    @Transactional
    public UserProfile completeRegistration(String keycloakId, String role, String companyName) {
        // Any logged-in user can call this, so ADMIN must not be self-assignable here.
        if (!"USER".equals(role) && !"EMPLOYER".equals(role)) {
            throw new IllegalArgumentException("Role must be USER or EMPLOYER, got: " + role);
        }
        UserProfile profile = userProfileRepository.findByKeycloakId(keycloakId)
                .orElseThrow(() -> new IllegalStateException("Profile missing; call /users/me first"));

        // Already completed unless a fresh profile with flag FALSE and stored role USER.
        if (!Boolean.FALSE.equals(profile.getRegistrationCompleted()) || !"USER".equals(profile.getRole())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Registration already completed");
        }

        if ("EMPLOYER".equals(role)) {
            if (companyName == null || companyName.isBlank()) {
                throw new IllegalArgumentException("Company name is required for employers");
            }
            Company company = profile.getCompany() != null ? profile.getCompany() : new Company();
            company.setName(companyName.trim());
            profile.setCompany(companyRepository.save(company));
        }

        keycloakAdminService.setUserRole(keycloakId, role);
        profile.setRole(role);
        profile.setRegistrationCompleted(Boolean.TRUE);

        return userProfileRepository.save(profile);
    }

    public UserProfile getOrCreateProfile(Jwt jwt) {
        String keycloakId = jwt.getSubject();
        String email = jwt.getClaimAsString("email");
        String firstName = jwt.getClaimAsString("given_name");
        String lastName = jwt.getClaimAsString("family_name");

        Optional<UserProfile> existing = userProfileRepository.findByKeycloakId(keycloakId);
        if (existing.isPresent()) {
            return existing.get();
        }

        UserProfile profile = new UserProfile();
        profile.setKeycloakId(keycloakId);
        profile.setEmail(email != null ? email : jwt.getClaimAsString("preferred_username"));
        profile.setFirstName(firstName != null ? firstName : "User");
        profile.setLastName(lastName != null ? lastName : "");
        // Mirror Keycloak's role so a seeded admin/employer is not shown as USER.
        profile.setRole(roleFrom(jwt));
        profile.setRegistrationCompleted(Boolean.FALSE);
        return userProfileRepository.save(profile);
    }

    private String roleFrom(Jwt jwt) {
        var realmAccess = jwt.getClaimAsMap("realm_access");
        if (realmAccess != null && realmAccess.get("roles") instanceof java.util.Collection<?> roles) {
            for (var name : List.of("ADMIN", "EMPLOYER", "USER")) {
                if (roles.contains(name)) return name;
            }
        }
        return "USER";
    }

    public UserProfile updateProfile(String keycloakId, UserProfile updated) {
        UserProfile profile = userProfileRepository.findByKeycloakId(keycloakId)
                .orElseThrow(() -> new RuntimeException("Profile not found"));
        profile.setFirstName(updated.getFirstName());
        profile.setLastName(updated.getLastName());
        profile.setPhone(updated.getPhone());
        return userProfileRepository.save(profile);
    }
}
