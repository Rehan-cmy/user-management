package com.example.usermanagement.service;

import com.example.usermanagement.model.Company;
import com.example.usermanagement.model.UserProfile;
import com.example.usermanagement.repository.CompanyRepository;
import com.example.usermanagement.repository.UserProfileRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserServiceTest {

    @Mock UserProfileRepository userProfileRepository;
    @Mock CompanyRepository companyRepository;
    @Mock KeycloakAdminService keycloakAdminService;
    @InjectMocks UserService userService;

    @Test
    void getOrCreateProfileCreatesProfileWithDefaults() {
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.empty());
        when(userProfileRepository.save(org.mockito.ArgumentMatchers.any(UserProfile.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        var profile = userService.getOrCreateProfile(jwt());

        assertThat(profile.getKeycloakId()).isEqualTo("kc-1");
        assertThat(profile.getRole()).isEqualTo("USER");
        assertThat(profile.getEmail()).isEqualTo("new@test.com");
    }

    @Test
    void completeRegistrationAssignsRoleAndCompany() {
        var existing = new UserProfile();
        existing.setKeycloakId("kc-1");
        existing.setRole("USER");
        existing.setRegistrationCompleted(Boolean.FALSE);
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.of(existing));
        when(companyRepository.save(org.mockito.ArgumentMatchers.any(Company.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        when(userProfileRepository.save(org.mockito.ArgumentMatchers.any(UserProfile.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        var profile = userService.completeRegistration("kc-1", "EMPLOYER", "Acme");

        assertThat(profile.getRole()).isEqualTo("EMPLOYER");
        assertThat(profile.getCompany().getName()).isEqualTo("Acme");
        verify(keycloakAdminService).setUserRole("kc-1", "EMPLOYER");
    }

    @Test
    void completeRegistrationAsUserLeavesCompanyNull() {
        var existing = new UserProfile();
        existing.setKeycloakId("kc-1");
        existing.setRole("USER");
        existing.setRegistrationCompleted(Boolean.FALSE);
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.of(existing));
        when(userProfileRepository.save(org.mockito.ArgumentMatchers.any(UserProfile.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        var profile = userService.completeRegistration("kc-1", "USER", null);

        assertThat(profile.getCompany()).isNull();
        verify(keycloakAdminService).setUserRole("kc-1", "USER");
    }

    @Test
    void completeRegistrationFailsWithoutProfile() {
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.completeRegistration("kc-1", "USER", null))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void completeRegistrationRefusesSelfAssignedAdmin() {
        assertThatThrownBy(() -> userService.completeRegistration("kc-1", "ADMIN", null))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(keycloakAdminService);
    }

    @Test
    void employerWithoutCompanyNameIsRejected() {
        var existing = new UserProfile();
        existing.setKeycloakId("kc-1");
        existing.setRole("USER");
        existing.setRegistrationCompleted(Boolean.FALSE);
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> userService.completeRegistration("kc-1", "EMPLOYER", "  "))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(keycloakAdminService);
    }

    @Test
    void getOrCreateProfileMirrorsKeycloakRealmRole() {
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.empty());
        when(userProfileRepository.save(org.mockito.ArgumentMatchers.any(UserProfile.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        // offline_access is also in realm_access.roles; ADMIN must win, not USER.
        var adminJwt = org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t")
                .header("alg", "none").claim("sub", "kc-1").claim("email", "a@test.com")
                .claim("realm_access", Map.of("roles", List.of("offline_access", "ADMIN")))
                .build();

        assertThat(userService.getOrCreateProfile(adminJwt).getRole()).isEqualTo("ADMIN");
    }

    @Test
    void completeRegistrationRejectsAdminAnyCase() {
        for (String r : List.of("ADMIN", "admin", "Admin")) {
            assertThatThrownBy(() -> userService.completeRegistration("kc-1", r, null))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void completeRegistrationSecondCallReturns409() {
        var existing = new UserProfile();
        existing.setKeycloakId("kc-1");
        existing.setRole("USER");
        existing.setRegistrationCompleted(Boolean.TRUE);
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> userService.completeRegistration("kc-1", "USER", null))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        org.mockito.Mockito.verifyNoInteractions(keycloakAdminService);
        org.mockito.Mockito.verify(userProfileRepository, org.mockito.Mockito.never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void completeRegistrationRejectsNonUserStoredRole() {
        for (String stored : List.of("ADMIN", "EMPLOYER")) {
            var existing = new UserProfile();
            existing.setKeycloakId("kc-1");
            existing.setRole(stored);
            existing.setRegistrationCompleted(Boolean.FALSE);
            when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.of(existing));
            assertThatThrownBy(() -> userService.completeRegistration("kc-1", "USER", null))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        }
    }

    @Test
    void completeRegistrationRejectsLegacyNull() {
        var existing = new UserProfile();
        existing.setKeycloakId("kc-1");
        existing.setRole("USER");
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.of(existing));
        assertThatThrownBy(() -> userService.completeRegistration("kc-1", "USER", null))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
    }

    @Test
    void completeRegistrationSetsFlagTrue() {
        var existing = new UserProfile();
        existing.setKeycloakId("kc-1");
        existing.setRole("USER");
        existing.setRegistrationCompleted(Boolean.FALSE);
        when(userProfileRepository.findByKeycloakId("kc-1")).thenReturn(Optional.of(existing));
        when(userProfileRepository.save(org.mockito.ArgumentMatchers.any(UserProfile.class)))
                .thenAnswer(inv -> inv.getArgument(0));
        var profile = userService.completeRegistration("kc-1", "USER", null);
        assertThat(profile.getRegistrationCompleted()).isTrue();
    }

    private org.springframework.security.oauth2.jwt.Jwt jwt() {
        return org.springframework.security.oauth2.jwt.Jwt.withTokenValue("t")
                .header("alg", "none").claim("sub", "kc-1").claim("email", "new@test.com").build();
    }
}