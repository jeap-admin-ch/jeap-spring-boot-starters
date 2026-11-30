package ch.admin.bit.jeap.vault;

import org.apache.commons.logging.LogFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.cloud.CloudPlatform;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class VaultBasePropertiesEnvPostProcessorTest {

    private final DeferredLogFactory deferredLogFactory = mock(DeferredLogFactory.class);

    @BeforeEach
    void setUp() {
        when(deferredLogFactory.getLog((Class<?>) any())).thenAnswer(invocation ->
                LogFactory.getLog(invocation.getArgument(0).getClass()));
    }

    @Test
    void postProcessEnvironment_whenVaultEnabled_thenShouldLoadBaseProperties() {
        VaultBasePropertiesEnvPostProcessor basePropsEnvPostProcessor = new VaultBasePropertiesEnvPostProcessor(deferredLogFactory);
        MockEnvironment env = new MockEnvironment();
        env.setProperty("spring.cloud.vault.enabled", "true");
        env.setProperty("jeap.vault.url", "http://foo");

        // when the post processor is applied
        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        // then vault base configuration should be set
        assertEquals("http://foo", env.getProperty("spring.cloud.vault.uri"));
        assertEquals("true", env.getProperty("spring.cloud.vault.kv.enabled"));

        // when the environment contains a property value and the post processor is applied again
        env.setProperty("spring.cloud.vault.uri", "http://updated");
        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        // then it should not overwrite the property value in the environment
        assertEquals("http://updated", env.getProperty("spring.cloud.vault.uri"));
    }

    @Test
    void postProcessEnvironment_whenKubernetes_thenShouldLoadRhosBasePropertiesByDefault() {
        VaultBasePropertiesEnvPostProcessor basePropsEnvPostProcessor = new VaultBasePropertiesEnvPostProcessor(deferredLogFactory);
        MockEnvironment env = new MockEnvironment();
        env.setProperty("jeap.vault.url", "http://foo");
        env.setProperty("spring.main.cloud-platform", CloudPlatform.KUBERNETES.toString());

        // when the post processor is applied
        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        // then vault base configuration should be set for Kubernetes/RHOS
        assertEquals("http://foo", env.getProperty("spring.cloud.vault.uri"));
        assertEquals("true", env.getProperty("spring.cloud.vault.kv.enabled"));
        assertEquals("KUBERNETES", env.getProperty("spring.cloud.vault.authentication"));

        // and not set for app-role
        assertNull(env.getProperty("spring.cloud.vault.app-role.role-id"));
        assertNull(env.getProperty("spring.cloud.vault.app-role.app-role-path"));

        // when the environment contains a property value and the post processor is applied again
        env.setProperty("spring.cloud.vault.uri", "http://updated");
        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        // then it should not overwrite the property value in the environment
        assertEquals("http://updated", env.getProperty("spring.cloud.vault.uri"));
    }

    @Test
    void postProcessEnvironment_whenVaultDisabled_thenShouldNotLoadBaseProperties() {
        VaultBasePropertiesEnvPostProcessor basePropsEnvPostProcessor = new VaultBasePropertiesEnvPostProcessor(deferredLogFactory);
        MockEnvironment env = new MockEnvironment();
        env.setProperty("spring.cloud.vault.enabled", "false");

        // when the post processor is applied
        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        // then vault base configuration should not have been sett
        assertNull(env.getProperty("spring.cloud.vault.kv.enabled"));
    }

    @Test
    void postProcessEnvironment_whenMigrationJob_thenShouldDisableVaultByDefault() {
        VaultBasePropertiesEnvPostProcessor basePropsEnvPostProcessor = new VaultBasePropertiesEnvPostProcessor(deferredLogFactory);
        MockEnvironment env = migrationJobEnvironment(CloudPlatform.KUBERNETES,
                Map.of("IS_INIT_CONTAINER_EXECUTION", "true"));

        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        assertEquals("false", env.getProperty("spring.cloud.vault.enabled"));
        assertNull(env.getProperty("spring.cloud.vault.authentication"));
    }

    @Test
    void postProcessEnvironment_whenMigrationJobWithVaultExplicitlyEnabled_thenShouldKeepVaultEnabled() {
        VaultBasePropertiesEnvPostProcessor basePropsEnvPostProcessor = new VaultBasePropertiesEnvPostProcessor(deferredLogFactory);
        MockEnvironment env = migrationJobEnvironment(CloudPlatform.KUBERNETES, Map.of(
                "IS_INIT_CONTAINER_EXECUTION", "true",
                "SPRING_CLOUD_VAULT_ENABLED", "true"));

        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        assertEquals("true", env.getProperty("spring.cloud.vault.enabled"));
        assertNull(env.getProperty("spring.cloud.vault.authentication"));
    }

    @Test
    void postProcessEnvironment_whenInitContainerFlagSetOutsideKubernetes_thenShouldLoadBaseProperties() {
        VaultBasePropertiesEnvPostProcessor basePropsEnvPostProcessor = new VaultBasePropertiesEnvPostProcessor(deferredLogFactory);
        MockEnvironment env = migrationJobEnvironment(CloudPlatform.NONE, Map.of("IS_INIT_CONTAINER_EXECUTION", "true"));

        basePropsEnvPostProcessor.postProcessEnvironment(env, null);

        assertNull(env.getProperty("spring.cloud.vault.enabled"));
        assertEquals("APPROLE", env.getProperty("spring.cloud.vault.authentication"));
    }

    private MockEnvironment migrationJobEnvironment(CloudPlatform platform, Map<String, Object> variables) {
        MockEnvironment env = new MockEnvironment() {
            @Override
            public Map<String, Object> getSystemEnvironment() {
                return variables;
            }
        };
        env.setProperty("spring.main.cloud-platform", platform.toString());
        env.getPropertySources().addFirst(new SystemEnvironmentPropertySource(
                StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, variables));
        return env;
    }

}
