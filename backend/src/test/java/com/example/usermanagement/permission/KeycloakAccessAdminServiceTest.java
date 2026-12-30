package com.example.usermanagement.permission;

import com.example.usermanagement.service.KeycloakAdminService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KeycloakAccessAdminServiceTest {

    private static final String SERVER = "http://keycloak.test";
    private static final String REALM_PATH = SERVER + "/admin/realms/user-management";
    private static final String TOKEN = "test-token-value";
    private static final String CLIENT_ROLES = REALM_PATH + "/clients/uuid-1/roles";
    private static final String EMPLOYER_COMPOSITES = REALM_PATH + "/roles/EMPLOYER/composites/clients/uuid-1";
    private static final String USER_COMPOSITES = REALM_PATH + "/roles/USER/composites/clients/uuid-1";
    private static final String USER_COMPOSITE_WRITE = REALM_PATH + "/roles/USER/composites";
    private static final String PERM_APP_REF = REALM_PATH + "/clients/uuid-1/roles/perm%3Aapp.a";
    private static final String DENY_APP_REF = REALM_PATH + "/clients/uuid-1/roles/deny%3Aapp.a";
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    private MockRestServiceServer server;
    private KeycloakCatalogClient catalog;
    private KeycloakAccessAdminService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        KeycloakAdminService adminService = mock(KeycloakAdminService.class);
        when(adminService.accessToken()).thenReturn(TOKEN);
        catalog = mock(KeycloakCatalogClient.class);
        when(catalog.clientUuid()).thenReturn("uuid-1");
        service = new KeycloakAccessAdminService(builder, adminService, catalog, SERVER, "user-management");
    }

    private void catalogHas(Permission... permissions) {
        when(catalog.permissions()).thenReturn(List.of(permissions));
    }

    private static Permission perm(String key, PermissionType type, boolean active, String parent) {
        Permission p = new Permission();
        p.setPermissionKey(key);
        p.setType(type);
        p.setActive(active);
        p.setParentKey(parent);
        p.setDescription(key + " description");
        return p;
    }

    @Test
    void readMatrixShowsAllowDenyAndNoneFromTheRealmRoleComposites() {
        catalogHas(
                perm("app.a", PermissionType.APPLICATION, true, null),
                perm("sub.b", PermissionType.SUBMENU, true, "app.a"),
                perm("usermgmt", PermissionType.SUBMENU, true, null),
                perm("api.x", PermissionType.API, true, null),
                perm("app.old", PermissionType.APPLICATION, false, null));
        server.expect(requestTo(EMPLOYER_COMPOSITES)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"id\":\"1\",\"name\":\"perm:app.a\"},{\"id\":\"2\",\"name\":\"deny:sub.b\"}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(USER_COMPOSITES)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"id\":\"3\",\"name\":\"perm:sub.b\"},{\"id\":\"4\",\"name\":\"deny:sub.b\"}]", MediaType.APPLICATION_JSON));

        List<Map<String, Object>> rows = service.readMatrix();

        assertThat(rows).extracting(r -> r.get("key")).containsExactly("app.a", "sub.b");
        assertThat(rows.get(0)).containsEntry("type", "APPLICATION");
        assertThat(rows.get(0).get("roles")).isEqualTo(Map.of("EMPLOYER", "ALLOW", "USER", "NONE"));
        // DENY wins when both composites are present, as in the evaluator.
        assertThat(rows.get(1).get("roles")).isEqualTo(Map.of("EMPLOYER", "DENY", "USER", "DENY"));
        server.verify();
    }

    @Test
    void readMatrixForbiddenNamesTheRightToView() {
        catalogHas(perm("app.a", PermissionType.APPLICATION, true, null));
        server.expect(requestTo(EMPLOYER_COMPOSITES)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> service.readMatrix())
                .hasMessageContaining("HTTP 403")
                .hasMessageContaining("view-realm")
                .hasMessageNotContaining(TOKEN);
    }

    @Test
    void applyChangeAllowAddsThePermCompositeAndRemovesTheDenyOne() {
        catalogHas(perm("app.a", PermissionType.APPLICATION, true, null));
        server.expect(requestTo(CLIENT_ROLES)).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(CLIENT_ROLES)).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(USER_COMPOSITES)).andRespond(withSuccess("[{\"name\":\"deny:app.a\"}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(PERM_APP_REF)).andRespond(withSuccess("{\"id\":\"id-perm\",\"name\":\"perm:app.a\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(USER_COMPOSITE_WRITE)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("[{\"id\":\"id-perm\",\"name\":\"perm:app.a\"}]"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));
        server.expect(requestTo(DENY_APP_REF)).andRespond(withSuccess("{\"id\":\"id-deny\",\"name\":\"deny:app.a\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(USER_COMPOSITE_WRITE)).andExpect(method(HttpMethod.DELETE))
                .andExpect(content().json("[{\"id\":\"id-deny\",\"name\":\"deny:app.a\"}]"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        service.applyChange("app.a", "USER", true);

        server.verify();
        verify(catalog).invalidate();
    }

    @Test
    void applyChangeDenyAddsTheDenyCompositeAndRemovesThePermOne() {
        catalogHas(perm("app.a", PermissionType.APPLICATION, true, null));
        server.expect(requestTo(CLIENT_ROLES)).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(CLIENT_ROLES)).andExpect(method(HttpMethod.POST)).andRespond(withStatus(HttpStatus.CREATED));
        server.expect(requestTo(USER_COMPOSITES)).andRespond(withSuccess("[{\"name\":\"perm:app.a\"}]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(DENY_APP_REF)).andRespond(withSuccess("{\"id\":\"id-deny\",\"name\":\"deny:app.a\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(USER_COMPOSITE_WRITE)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("[{\"id\":\"id-deny\",\"name\":\"deny:app.a\"}]"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));
        server.expect(requestTo(PERM_APP_REF)).andRespond(withSuccess("{\"id\":\"id-perm\",\"name\":\"perm:app.a\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(USER_COMPOSITE_WRITE)).andExpect(method(HttpMethod.DELETE))
                .andExpect(content().json("[{\"id\":\"id-perm\",\"name\":\"perm:app.a\"}]"))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        service.applyChange("app.a", "USER", false);

        server.verify();
        verify(catalog).invalidate();
    }

    @Test
    void applyChangeTreatsA409OnCreateAsAlreadyExisting() {
        catalogHas(perm("app.a", PermissionType.APPLICATION, true, null));
        server.expect(requestTo(CLIENT_ROLES)).andRespond(withStatus(HttpStatus.CONFLICT));
        server.expect(requestTo(CLIENT_ROLES)).andRespond(withStatus(HttpStatus.CONFLICT));
        server.expect(requestTo(USER_COMPOSITES)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        server.expect(requestTo(PERM_APP_REF)).andRespond(withSuccess("{\"id\":\"id-perm\",\"name\":\"perm:app.a\"}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(USER_COMPOSITE_WRITE)).andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.NO_CONTENT));

        service.applyChange("app.a", "USER", true);

        server.verify();
    }

    @Test
    void applyChange403NamesTheMissingRightAndTheStatusButNeverTheToken() {
        catalogHas(perm("app.a", PermissionType.APPLICATION, true, null));
        server.expect(requestTo(CLIENT_ROLES)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThatThrownBy(() -> service.applyChange("app.a", "USER", true))
                .isInstanceOf(KeycloakAccessAdminService.KeycloakRequestException.class)
                .hasMessageContaining("HTTP 403")
                .hasMessageContaining("manage-clients")
                .hasMessageNotContaining(TOKEN);
        verify(catalog).invalidate();
    }

    @Test
    void applyChangeNeverTouchesTheAdminRole() {
        catalogHas(perm("app.a", PermissionType.APPLICATION, true, null));

        assertThatThrownBy(() -> service.applyChange("app.a", "ADMIN", true))
                .isInstanceOf(IllegalArgumentException.class);
        server.verify();
    }

    @Test
    void applyChangeRejectsAKeyThatIsNotAManagedPermission() {
        catalogHas(perm("usermgmt", PermissionType.SUBMENU, true, null));

        assertThatThrownBy(() -> service.applyChange("usermgmt", "USER", true))
                .isInstanceOf(IllegalArgumentException.class);
        server.verify();
    }
}