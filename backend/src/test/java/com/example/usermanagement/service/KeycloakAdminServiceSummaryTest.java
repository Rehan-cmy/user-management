package com.example.usermanagement.service;

import org.junit.jupiter.api.Test;
import org.keycloak.representations.idm.UserRepresentation;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class KeycloakAdminServiceSummaryTest {

    private final KeycloakAdminService service = mock(KeycloakAdminService.class, CALLS_REAL_METHODS);

    private static UserRepresentation user(String id, boolean enabled) {
        var u = new UserRepresentation();
        u.setId(id);
        u.setEnabled(enabled);
        return u;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> byRole(Map<String, Object> summary) {
        return (Map<String, Long>) summary.get("byRole");
    }

    @Test
    void countsRolesAndEnabledState() {
        // CALLS_REAL_METHODS so usersSummary() runs but the Keycloak calls stay stubbed.
        var admins = user("u1", true);
        var employers = user("u2", true);
        var plain = user("u3", false);
        doReturn(List.of(admins, employers, plain)).when(service).getAllUsers();
        doReturn(List.of("ADMIN")).when(service).getUserRoles("u1");
        doReturn(List.of("EMPLOYER")).when(service).getUserRoles("u2");
        doReturn(List.of("USER", "default-roles-user-management")).when(service).getUserRoles("u3");

        Map<String, Object> summary = service.usersSummary();

        assertThat(summary).containsEntry("total", 3).containsEntry("enabled", 2L).containsEntry("disabled", 1L);
        assertThat(byRole(summary))
                .containsEntry("ADMIN", 1L)
                .containsEntry("EMPLOYER", 1L)
                .containsEntry("USER", 1L);
    }

    @Test
    void returnsZeroedRolesWhenThereAreNoUsers() {
        doReturn(List.of()).when(service).getAllUsers();

        Map<String, Object> summary = service.usersSummary();

        assertThat(summary).containsEntry("total", 0).containsEntry("enabled", 0L).containsEntry("disabled", 0L);
        assertThat(byRole(summary))
                .containsEntry("ADMIN", 0L).containsEntry("EMPLOYER", 0L).containsEntry("USER", 0L);
    }
}