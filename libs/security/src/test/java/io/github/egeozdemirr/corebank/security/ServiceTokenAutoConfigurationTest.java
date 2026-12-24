package io.github.egeozdemirr.corebank.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.security.oauth2.client.autoconfigure.OAuth2ClientAutoConfiguration;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.grpc.client.interceptor.security.TokenSupplier;

/** Only a service that names its client registration gets the service account token. */
class ServiceTokenAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(OAuth2ClientAutoConfiguration.class,
                    ServiceTokenAutoConfiguration.class))
            .withBean(Clock.class, Clock::systemUTC)
            .withPropertyValues(
                    "spring.security.oauth2.client.registration.account-service.provider=corebank",
                    "spring.security.oauth2.client.registration.account-service.client-id=some-service",
                    "spring.security.oauth2.client.registration.account-service.client-secret=not-a-secret",
                    "spring.security.oauth2.client.registration.account-service.authorization-grant-type="
                            + "client_credentials",
                    "spring.security.oauth2.client.provider.corebank.token-uri=http://keycloak.test/token");

    @Test
    void serviceNamingItsRegistration_getsTheSupplier() {
        runner.withPropertyValues("corebank.security.service-token.registration-id=account-service",
                        "corebank.security.service-token.request-timeout=1s",
                        "corebank.security.service-token.refresh-before-expiry=60s")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(ServiceAccountTokenSupplier.class));
    }

    /** A service that only reads over HTTP, such as itgc-controls, which may not even know gRPC (ADR-0033). */
    @Test
    void serviceWithoutGrpc_getsTheTokenAlone() {
        runner.withClassLoader(new FilteredClassLoader(TokenSupplier.class))
                .withPropertyValues("corebank.security.service-token.registration-id=account-service",
                        "corebank.security.service-token.request-timeout=1s",
                        "corebank.security.service-token.refresh-before-expiry=60s")
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(ServiceAccountToken.class)
                        .doesNotHaveBean("serviceAccountTokenSupplier"));
    }

    @Test
    void serviceWithoutTheSetting_getsNone() {
        runner.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ServiceAccountTokenSupplier.class));
    }

    @Test
    void incompleteSettings_stopTheStart() {
        runner.withPropertyValues("corebank.security.service-token.registration-id=account-service")
                .run(context -> assertThat(context).hasFailed());
    }
}
