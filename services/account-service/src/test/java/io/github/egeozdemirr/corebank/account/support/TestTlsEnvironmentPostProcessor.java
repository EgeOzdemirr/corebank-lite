package io.github.egeozdemirr.corebank.account.support;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives every test application the server certificate of {@link TestCertificates#SERVICE} as inline PEM, in place of
 * the development files application.yml points to. Registered in META-INF/spring.factories of the test resources.
 */
public class TestTlsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    private static final String BUNDLE = "spring.ssl.bundle.pem.grpc-server.keystore.";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(new MapPropertySource("testTlsCertificates", Map.of(
                BUNDLE + "certificate", TestCertificates.SERVICE.serverCertificate(),
                BUNDLE + "private-key", TestCertificates.SERVICE.serverPrivateKey())));
    }
}
