package com.example.usermanagement.permission;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.example.usermanagement.service.KeycloakAdminService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class KeycloakCatalogClientTest {

    private static final String SERVER = "http://keycloak.test";
    private static final String REALM_PATH = SERVER + "/admin/realms/user-management";
    private static final String CLIENTS_URL = REALM_PATH + "/clients?clientId=access-catalog";
    private static final String ROLES_URL = REALM_PATH + "/clients/uuid-1/roles?first=0&max=1000&briefRepresentation=false";
    private static final String ROLE_URL = REALM_PATH + "/clients/uuid-1/roles/perm%3Aapi.x";
    private static final String TOKEN = "test-token-value";
    private static final long SECOND = 1_000_000_000L;

    private static final String CLIENT_JSON = "[{\"id\":\"uuid-1\",\"clientId\":\"access-catalog\"}]";

    private static final String ROLES_JSON = """
            [
              {"name":"perm:usermgmt.profile","description":"User profile page","attributes":{"type":["PAGE"],"parentKey":["usermgmt"],"description":["User profile page"],"userGrantRequired":["false"],"active":["true"]}},
              {"name":"perm:api.users.me.read","description":"GET /api/users/me","attributes":{"type":["API"],"parentKey":[""],"description":["GET /api/users/me"],"userGrantRequired":["true"],"active":["true"]}},
              {"name":"usermgmt","description":"not a permission","attributes":{"type":["PAGE"]}},
              {"name":"deny:app.employer-portal","description":"deny","attributes":{}}
            ]
            """;

    private RestClient.Builder builder;
    private MockRestServiceServer server;
    private KeycloakAdminService adminService;
    private AtomicLong clock;
    private Logger logger;
    private ListAppender<ILoggingEvent> logs;

    @BeforeEach
    void setUp() {
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        adminService = mock(KeycloakAdminService.class);
        when(adminService.accessToken()).thenReturn(TOKEN);
        clock = new AtomicLong(0);
        logger = (Logger) LoggerFactory.getLogger(KeycloakCatalogClient.class);
        logs = new ListAppender<>();
        logs.start();
        logger.addAppender(logs);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(logs);
    }

    private KeycloakCatalogClient client(long ttlSeconds) {
        return new KeycloakCatalogClient(builder, adminService, SERVER, "user-management", "access-catalog",
                ttlSeconds, clock::get);
    }

    private void expectClientLookup() {
        server.expect(requestTo(CLIENTS_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(CLIENT_JSON, MediaType.APPLICATION_JSON));
    }

    private void expectRoleList(String json) {
        server.expect(requestTo(ROLES_URL))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + TOKEN))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private String warnings() {
        return logs.list.stream()
                .filter(e -> e.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .collect(Collectors.joining("\n"));
    }

    private static Permission byKey(List<Permission> permissions, String key) {
        return permissions.stream().filter(p -> key.equals(p.getPermissionKey())).findFirst().orElseThrow();
    }

    @Test
    void attributesAreParsedIntoPermissions() {
        expectClientLookup();
        expectRoleList(ROLES_JSON);

        List<Permission> permissions = client(60).permissions();

        assertThat(permissions).hasSize(2);
        Permission profile = byKey(permissions, "usermgmt.profile");
        assertThat(profile.getType()).isEqualTo(PermissionType.PAGE);
        assertThat(profile.getParentKey()).isEqualTo("usermgmt");
        assertThat(profile.getDescription()).isEqualTo("User profile page");
        assertThat(profile.isUserGrantRequired()).isFalse();
        assertThat(profile.isActive()).isTrue();

        Permission read = byKey(permissions, "api.users.me.read");
        assertThat(read.getType()).isEqualTo(PermissionType.API);
        assertThat(read.getParentKey()).isNull();
        assertThat(read.isUserGrantRequired()).isTrue();
        assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
                .contains("Catalog loaded from Keycloak: 2 permissions");
        server.verify();
    }

    @Test
    void rolesWithoutPermPrefixAreIgnored() {
        expectClientLookup();
        expectRoleList("""
                [
                  {"name":"usermgmt","attributes":null},
                  {"name":"deny:app.employer-portal","attributes":{}}
                ]
                """);

        assertThat(client(60).permissions()).isEmpty();
        server.verify();
    }

    @Test
    void roleWithoutAttributesIsFetchedIndividually() {
        expectClientLookup();
        expectRoleList("""
                [{"name":"perm:api.x","description":"GET x","attributes":null}]
                """);
        server.expect(requestTo(ROLE_URL))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("""
                        {"name":"perm:api.x","description":"GET x","attributes":{"type":["API"],"parentKey":[""],"description":["GET x"],"userGrantRequired":["false"],"active":["true"]}}
                        """, MediaType.APPLICATION_JSON));

        List<Permission> permissions = client(60).permissions();

        assertThat(permissions).hasSize(1);
        Permission api = permissions.get(0);
        assertThat(api.getPermissionKey()).isEqualTo("api.x");
        assertThat(api.getType()).isEqualTo(PermissionType.API);
        assertThat(api.getParentKey()).isNull();
        assertThat(api.isActive()).isTrue();
        server.verify();
    }

    @Test
    void ttlIsRespected() {
        // Expectations are ordered: the client lookup, the first role list, then the reload after the TTL.
        // A request at 30 s would consume the reload expectation, and the 61 s call would then fail.
        KeycloakCatalogClient client = client(60);
        expectClientLookup();
        expectRoleList(ROLES_JSON);
        expectRoleList(ROLES_JSON);
        assertThat(client.permissions()).hasSize(2);

        clock.set(30 * SECOND);
        assertThat(client.permissions()).hasSize(2);

        clock.set(61 * SECOND);
        assertThat(client.permissions()).hasSize(2);
        server.verify();
    }

    @Test
    void failedRefreshKeepsTheLastGoodCopy() {
        KeycloakCatalogClient client = client(60);
        expectClientLookup();
        expectRoleList(ROLES_JSON);
        server.expect(requestTo(ROLES_URL)).andRespond(withServerError());
        assertThat(client.permissions()).hasSize(2);

        clock.set(61 * SECOND);

        assertThat(client.permissions()).hasSize(2);
        assertThat(warnings()).contains("HTTP 500").contains("Keeping the last good catalog (2 permissions)");
        server.verify();
    }

    @Test
    void firstFailureGivesAnEmptyCatalog() {
        server.expect(requestTo(CLIENTS_URL)).andRespond(withServerError());

        assertThat(client(60).permissions()).isEmpty();
        assertThat(warnings()).contains("HTTP 500").contains("No catalog yet");
        server.verify();
    }

    @Test
    void forbiddenGivesAWarningThatNamesTheMissingRightAndThePath() {
        server.expect(requestTo(CLIENTS_URL)).andRespond(withStatus(HttpStatus.FORBIDDEN));

        assertThat(client(60).permissions()).isEmpty();
        assertThat(warnings())
                .contains("HTTP 403")
                .contains("/clients?clientId=access-catalog")
                .contains("view-clients")
                .doesNotContain(TOKEN);
        server.verify();
    }

    // An empty client list is reported as "not found", and the WARN must say that rather than just the exception type.
    @Test
    void emptyClientListSaysTheClientWasNotFound() {
        server.expect(requestTo(CLIENTS_URL)).andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));

        assertThat(client(60).permissions()).isEmpty();
        assertThat(warnings())
                .contains("client 'access-catalog' not found in realm user-management")
                .doesNotContain(TOKEN);
        server.verify();
    }
}