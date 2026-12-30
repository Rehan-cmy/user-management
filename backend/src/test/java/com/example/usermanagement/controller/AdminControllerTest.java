package com.example.usermanagement.controller;

import com.example.usermanagement.repository.UserProfileRepository;
import com.example.usermanagement.service.KeycloakAdminService;
import org.junit.jupiter.api.Test;
import org.keycloak.representations.idm.UserRepresentation;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.http.ResponseEntity;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class AdminControllerTest {

    private final KeycloakAdminService keycloak = mock(KeycloakAdminService.class);
    private final UserProfileRepository profiles = mock(UserProfileRepository.class);
    private final AdminController controller = new AdminController(keycloak, profiles);

    @Test
    void rejectsUnknownRole() {
        assertThat(controller.setUserRole(null, "u1", "SUPERUSER").getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(keycloak);
    }

    @Test
    void acceptsKnownRoleAndMirrorsItIntoProfile() {
        when(profiles.findByKeycloakId("u1")).thenReturn(java.util.Optional.empty());

        assertThat(controller.setUserRole(null, "u1", "EMPLOYER").getStatusCode().value()).isEqualTo(200);
        verify(keycloak).setUserRole("u1", "EMPLOYER");
    }

    @Test
    void mapsKeycloakUsersWithRolesForTheTable() {
        var u = new UserRepresentation();
        u.setId("u1");
        u.setUsername("a@test.com");
        u.setEmail("a@test.com");
        u.setEnabled(true);
        when(keycloak.getAllUsers()).thenReturn(List.of(u));
        when(keycloak.getUserRoles("u1")).thenReturn(List.of("EMPLOYER"));
        when(profiles.findAll()).thenReturn(List.of());

        List<Map<String, Object>> rows = controller.getAllUsers().getBody();

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)).containsEntry("username", "a@test.com")
                .containsEntry("roles", List.of("EMPLOYER"))
                .containsEntry("companyName", "");
    }

    private Jwt jwt(String sub) {
        return Jwt.withTokenValue("t").header("alg", "none").subject(sub).build();
    }

    @Test
    void rejectsSelfDisable() {
        Jwt jwt = jwt("u1");
        assertThat(controller.setUserStatus(jwt, "u1", false).getStatusCode().value()).isEqualTo(400);
        verifyNoInteractions(keycloak);
    }

    @Test
    void rejectsLastEnabledAdminDisable() {
        Jwt jwt = jwt("admin-2");
        UserRepresentation target = new UserRepresentation();
        target.setId("u1");
        target.setEnabled(true);
        when(keycloak.getAllUsers()).thenReturn(List.of(target));
        when(keycloak.getUserRoles("u1")).thenReturn(List.of("ADMIN"));
        when(keycloak.countEnabledAdmins()).thenReturn(1L);

        assertThat(controller.setUserStatus(jwt, "u1", false).getStatusCode().value()).isEqualTo(400);
        verify(keycloak, never()).setUserStatus(anyString(), anyBoolean());
    }

    @Test
    void callsLogoutAfterDisable() {
        Jwt jwt = jwt("admin-2");
        assertThat(controller.setUserStatus(jwt, "u1", false).getStatusCode().value()).isEqualTo(200);
        verify(keycloak).setUserStatus("u1", false);
        verify(keycloak).logoutUser("u1");
    }

    @Test
    void logoutFailureDoesNotFailRequest() {
        Jwt jwt = jwt("admin-2");
        doThrow(new RuntimeException("boom")).when(keycloak).logoutUser("u1");

        assertThat(controller.setUserStatus(jwt, "u1", false).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void rejectsSelfRoleChange() {
        Jwt jwt = jwt("u1");
        assertThat(controller.setUserRole(jwt, "u1", "EMPLOYER").getStatusCode().value()).isEqualTo(400);
        verify(keycloak, never()).setUserRole(anyString(), anyString());
    }
}