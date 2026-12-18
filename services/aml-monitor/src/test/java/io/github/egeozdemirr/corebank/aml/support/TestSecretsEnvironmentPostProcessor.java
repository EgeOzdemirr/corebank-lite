package io.github.egeozdemirr.corebank.aml.support;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives every test application the {@link TestKeys}, made in the test JVM instead of read from files or the
 * environment. Registered in META-INF/spring.factories of the test resources.
 */
public class TestSecretsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(new MapPropertySource("testSecrets", Map.of(
                "corebank.crypto.field-keys", TestKeys.FIELD_KEYS,
                "corebank.crypto.iban-index-key", TestKeys.IBAN_INDEX_KEY)));
    }
}
