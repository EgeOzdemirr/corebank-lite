package io.github.egeozdemirr.corebank.audit.support;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives every test application the {@link TestKeys} (ADR-0014), made in the test JVM instead of read from files or
 * the environment. Registered in META-INF/spring.factories of the test resources.
 */
public class TestSecretsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(new MapPropertySource("testSecrets",
                Map.of("corebank.crypto.payload-keys", TestKeys.PAYLOAD_KEYS,
                        "corebank.crypto.subject-index-key", TestKeys.SUBJECT_INDEX_KEY)));
    }
}
