package io.github.egeozdemirr.corebank.gateway.support;

import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Gives every test application its secrets, made in the test JVM instead of read from files or the environment: the
 * CA of {@link TestCertificates#SERVICE} as inline PEM, trusted for Redis, the gateway's Redis user and password
 * ({@link TestKeys}), and a Kafka password, which no broker of these tests asks for. Registered in
 * META-INF/spring.factories of the test resources.
 */
public class TestSecretsEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        environment.getPropertySources().addFirst(new MapPropertySource("testSecrets", Map.of(
                "spring.ssl.bundle.pem.redis.truststore.certificate", TestCertificates.SERVICE.caCertificate(),
                "spring.data.redis.username", TestKeys.REDIS_GATEWAY_USERNAME,
                "spring.data.redis.password", TestKeys.REDIS_GATEWAY_PASSWORD,
                "KAFKA_GATEWAY_PASSWORD", TestKeys.newPassword())));
    }
}
