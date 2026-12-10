package io.github.egeozdemirr.corebank.transfer.support;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives every test application its secrets, made in the test JVM instead of read from files or the environment:
 * <ul>
 *   <li>the CA of {@link TestCertificates#SERVICE} as inline PEM, trusted for gRPC (ADR-0013) and Redis;</li>
 *   <li>the server bundle of the payment initiation API, and one for the fake account-service that tests may serve
 *   over TLS;</li>
 *   <li>the {@link TestKeys}: field encryption, idempotency HMAC (ADR-0014) and the Redis user's password.</li>
 * </ul>
 * Registered in META-INF/spring.factories of the test resources.
 */
public class TestSecretsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    /** The bundle a test names in {@code spring.grpc.server.ssl.bundle} to serve the fake over TLS. */
    public static final String FAKE_SERVER_BUNDLE = "fake-account-service";
    /** As {@link #FAKE_SERVER_BUNDLE}, but signed by a CA transfer-service does not trust. */
    public static final String UNTRUSTED_FAKE_SERVER_BUNDLE = "untrusted-fake-account-service";

    private static final TestCertificates UNTRUSTED = TestCertificates.issue("untrusted test CA");

    private static final String BUNDLES = "spring.ssl.bundle.pem.";

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(new MapPropertySource("testSecrets", Map.ofEntries(
                Map.entry(BUNDLES + "grpc-account-service.truststore.certificate",
                        TestCertificates.SERVICE.caCertificate()),
                Map.entry(BUNDLES + "redis.truststore.certificate", TestCertificates.SERVICE.caCertificate()),
                Map.entry(BUNDLES + "grpc-server.keystore.certificate", TestCertificates.SERVICE.serverCertificate()),
                Map.entry(BUNDLES + "grpc-server.keystore.private-key", TestCertificates.SERVICE.serverPrivateKey()),
                Map.entry(BUNDLES + FAKE_SERVER_BUNDLE + ".keystore.certificate",
                        TestCertificates.SERVICE.serverCertificate()),
                Map.entry(BUNDLES + FAKE_SERVER_BUNDLE + ".keystore.private-key",
                        TestCertificates.SERVICE.serverPrivateKey()),
                Map.entry(BUNDLES + UNTRUSTED_FAKE_SERVER_BUNDLE + ".keystore.certificate",
                        UNTRUSTED.serverCertificate()),
                Map.entry(BUNDLES + UNTRUSTED_FAKE_SERVER_BUNDLE + ".keystore.private-key",
                        UNTRUSTED.serverPrivateKey()),
                Map.entry("spring.data.redis.username", TestKeys.REDIS_USERNAME),
                Map.entry("spring.data.redis.password", TestKeys.REDIS_PASSWORD),
                Map.entry("corebank.crypto.field-keys", TestKeys.FIELD_KEYS),
                Map.entry("corebank.crypto.idempotency-hmac-key", TestKeys.IDEMPOTENCY_HMAC_KEY))));
    }
}
