package io.github.egeozdemirr.corebank.transfer.support;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives every test application the CA of {@link TestCertificates#SERVICE} as inline PEM, in place of the development
 * file application.yml points to, and a server bundle for the fake account-service that tests may serve over TLS.
 * Registered in META-INF/spring.factories of the test resources.
 */
public class TestTlsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /** The bundle a test names in {@code spring.grpc.server.ssl.bundle} to serve the fake over TLS. */
    public static final String FAKE_SERVER_BUNDLE = "fake-account-service";
    /** As {@link #FAKE_SERVER_BUNDLE}, but signed by a CA transfer-service does not trust. */
    public static final String UNTRUSTED_FAKE_SERVER_BUNDLE = "untrusted-fake-account-service";

    private static final TestCertificates UNTRUSTED = TestCertificates.issue("untrusted test CA");

    private static final String BUNDLES = "spring.ssl.bundle.pem.";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(new MapPropertySource("testTlsCertificates", Map.of(
                BUNDLES + "grpc-account-service.truststore.certificate", TestCertificates.SERVICE.caCertificate(),
                BUNDLES + FAKE_SERVER_BUNDLE + ".keystore.certificate", TestCertificates.SERVICE.serverCertificate(),
                BUNDLES + FAKE_SERVER_BUNDLE + ".keystore.private-key", TestCertificates.SERVICE.serverPrivateKey(),
                BUNDLES + UNTRUSTED_FAKE_SERVER_BUNDLE + ".keystore.certificate", UNTRUSTED.serverCertificate(),
                BUNDLES + UNTRUSTED_FAKE_SERVER_BUNDLE + ".keystore.private-key", UNTRUSTED.serverPrivateKey())));
    }
}
