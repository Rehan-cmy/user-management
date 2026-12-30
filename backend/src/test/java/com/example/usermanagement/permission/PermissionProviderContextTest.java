package com.example.usermanagement.permission;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PermissionProviderContextTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner() {
        @Override
        public ApplicationContextRunner withUserConfiguration(Class<?>... userClasses) {
            return super.withUserConfiguration(userClasses)
                    // Keep machine environment variables (such as PERMISSION_SOURCE) out of these tests.
                    .withInitializer(context -> context.getEnvironment().getPropertySources()
                            .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
                    .withBean(PermissionRepository.class, () -> mock(PermissionRepository.class))
                    .withBean(RolePermissionRepository.class, () -> mock(RolePermissionRepository.class))
                    .withBean(UserPermissionRepository.class, () -> mock(UserPermissionRepository.class))
                    .withBean(KeycloakCatalogClient.class, () -> mock(KeycloakCatalogClient.class));
        }
    };

    @Test
    void databaseMode_selectsLocalPermissionProviderOnly() {
        contextRunner
                .withUserConfiguration(LocalPermissionProvider.class, KeycloakTokenPermissionProvider.class, DatabasePermissionSourceLogger.class)
                .withPropertyValues("permission.source=database")
                .run(context -> {
                    assertThat(context).hasSingleBean(PermissionProvider.class);
                    assertThat(context.getBean(PermissionProvider.class)).isInstanceOf(LocalPermissionProvider.class);
                    assertThat(context).doesNotHaveBean(KeycloakTokenPermissionProvider.class);
                });
    }

    @Test
    void missingProperty_defaultsToDatabaseMode() {
        contextRunner
                .withUserConfiguration(LocalPermissionProvider.class, KeycloakTokenPermissionProvider.class, DatabasePermissionSourceLogger.class)
                .run(context -> {
                    assertThat(context).hasSingleBean(PermissionProvider.class);
                    assertThat(context.getBean(PermissionProvider.class)).isInstanceOf(LocalPermissionProvider.class);
                    assertThat(context).doesNotHaveBean(KeycloakTokenPermissionProvider.class);
                });
    }

    @Test
    void keycloakMode_selectsKeycloakTokenPermissionProviderAsPrimary() {
        contextRunner
                .withUserConfiguration(LocalPermissionProvider.class, KeycloakTokenPermissionProvider.class, DatabasePermissionSourceLogger.class)
                .withPropertyValues("permission.source=keycloak")
                .run(context -> {
                    assertThat(context).hasBean("localPermissionProvider");
                    assertThat(context).hasBean("keycloakTokenPermissionProvider");
                    assertThat(context.getBean(PermissionProvider.class)).isInstanceOf(KeycloakTokenPermissionProvider.class);
                });
    }
}
