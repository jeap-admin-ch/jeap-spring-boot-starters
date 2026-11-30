package ch.admin.bit.jeap.vault;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.vault.core.VaultOperations;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VaultMigrationJobIT {

    @Test
    void migrationJobStartsWithoutVaultCredentials() {
        StandardEnvironment environment = new StandardEnvironment() {
            @Override
            public Map<String, Object> getSystemEnvironment() {
                return Map.of("IS_INIT_CONTAINER_EXECUTION", "true");
            }
        };
        SpringApplication application = new SpringApplication(VaultTestApp.class);
        application.setEnvironment(environment);

        try (ConfigurableApplicationContext context = application.run(
                "--server.port=0", "--spring.config.import=optional:vault://")) {
            assertEquals("false", context.getEnvironment().getProperty("spring.cloud.vault.enabled"));
            assertTrue(context.getBeansOfType(VaultOperations.class).isEmpty());
        }
    }
}
