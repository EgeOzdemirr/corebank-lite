package io.github.egeozdemirr.corebank.account.support;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives every test application its secrets, made in the test JVM instead of read from files or the environment: the
 * server certificate of {@link TestCertificates#SERVICE} as inline PEM (ADR-0013) and the {@link TestKeys} (ADR-0014).
 * Registered in META-INF/spring.factories of the test resources.
 */
public class TestSecretsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String BUNDLE = "spring.ssl.bundle.pem.grpc-server.keystore.";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(new MapPropertySource("testSecrets", Map.of(
                BUNDLE + "certificate", TestCertificates.SERVICE.serverCertificate(),
                BUNDLE + "private-key", TestCertificates.SERVICE.serverPrivateKey(),
                "corebank.crypto.field-keys", TestKeys.FIELD_KEYS,
                "corebank.crypto.tckn-index-key", TestKeys.TCKN_INDEX_KEY)));
    }
}
