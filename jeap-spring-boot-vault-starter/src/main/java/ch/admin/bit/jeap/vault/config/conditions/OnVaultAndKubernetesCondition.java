package ch.admin.bit.jeap.vault.config.conditions;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.boot.cloud.CloudPlatform;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.env.Environment;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Condition that checks if Vault is enabled with Kubernetes authentication on a Kubernetes platform.
 */
public class OnVaultAndKubernetesCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        Environment environment = context.getEnvironment();
        boolean enabled = environment.getProperty("spring.cloud.vault.enabled", Boolean.class, true);
        String authentication = environment.getProperty("spring.cloud.vault.authentication");

        if (enabled && "KUBERNETES".equalsIgnoreCase(authentication) && CloudPlatform.KUBERNETES.isActive(environment)) {
            return ConditionOutcome.match();
        }
        return ConditionOutcome.noMatch("Condition: No Vault with Kubernetes detected.");
    }
}
