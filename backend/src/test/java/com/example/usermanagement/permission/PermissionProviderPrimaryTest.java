package com.example.usermanagement.permission;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

// Checks that exactly one PermissionProvider bean is primary in each permission.source mode.
class PermissionProviderPrimaryTest {

    private ApplicationContextRunner runner() {
        return new ApplicationContextRunner()
                // Keep machine environment variables (such as PERMISSION_SOURCE) out of these tests.
                .withInitializer(context -> context.getEnvironment().getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
                .withBean(PermissionRepository.class, () -> mock(PermissionRepository.class))
                .withBean(RolePermissionRepository.class, () -> mock(RolePermissionRepository.class))
                .withBean(UserPermissionRepository.class, () -> mock(UserPermissionRepository.class))
                .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class))
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(KeycloakCatalogClient.class, () -> mock(KeycloakCatalogClient.class))
                .withUserConfiguration(
                        LocalPermissionProvider.class,
                        CachedPermissionProvider.class,
                        KeycloakTokenPermissionProvider.class,
                        PermissionSeeder.class);
    }

    private static long primaryCount(AssertableApplicationContext context) {
        ConfigurableApplicationContext source = context.getSourceApplicationContext(ConfigurableApplicationContext.class);
        return Arrays.stream(source.getBeanNamesForType(PermissionProvider.class))
                .filter(name -> source.getBeanFactory().getBeanDefinition(name).isPrimary())
                .count();
    }

    @Test
    void databaseMode_exactlyOnePrimary_isCachedProvider() {
        runner().withPropertyValues("permission.source=database").run(context -> {
            assertThat(primaryCount(context)).isEqualTo(1);
            assertThat(context.getBean(PermissionProvider.class)).isInstanceOf(CachedPermissionProvider.class);
            assertThat(context).doesNotHaveBean(KeycloakTokenPermissionProvider.class);
            assertThat(context).hasSingleBean(PermissionSeeder.class);
        });
    }

    @Test
    void missingProperty_behavesLikeDatabaseMode() {
        runner().run(context -> {
            assertThat(primaryCount(context)).isEqualTo(1);
            assertThat(context.getBean(PermissionProvider.class)).isInstanceOf(CachedPermissionProvider.class);
            assertThat(context).doesNotHaveBean(KeycloakTokenPermissionProvider.class);
        });
    }

    @Test
    void keycloakMode_exactlyOnePrimary_isKeycloakProvider() {
        runner().withPropertyValues("permission.source=keycloak").run(context -> {
            assertThat(primaryCount(context)).isEqualTo(1);
            assertThat(context.getBean(PermissionProvider.class)).isInstanceOf(KeycloakTokenPermissionProvider.class);
            assertThat(context).doesNotHaveBean(CachedPermissionProvider.class);
            assertThat(context).hasSingleBean(LocalPermissionProvider.class);
            assertThat(context).doesNotHaveBean(PermissionSeeder.class);
        });
    }
}
