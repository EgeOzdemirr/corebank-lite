package io.github.egeozdemirr.corebank.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

class ResourceServerAutoConfigurationTest {

    private final WebApplicationContextRunner web = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ResourceServerAutoConfiguration.class,
                    JacksonAutoConfiguration.class, ServletWebSecurityAutoConfiguration.class))
            .withPropertyValues("corebank.security.token.issuer-uri=http://keycloak.test/realms/corebank",
                    "corebank.security.token.jwk-set-uri=http://keycloak.test/realms/corebank/certs",
                    "corebank.security.token.audience=account-service");

    @Test
    void servletService_getsDecoderProblemHandlerAndManagementChain() {
        web.run(context -> assertThat(context).hasNotFailed()
                .hasSingleBean(JwtDecoder.class)
                .hasSingleBean(ProblemDetailSecurityHandler.class)
                .hasBean("managementSecurity")
                .getBean(TokenProperties.class).extracting(TokenProperties::audience).isEqualTo("account-service"));
    }

    @Test
    void serviceWithItsOwnDecoder_keepsIt() {
        web.withUserConfiguration(OwnDecoder.class)
                .run(context -> assertThat(context).getBean(JwtDecoder.class).isSameAs(OwnDecoder.DECODER));
    }

    @Test
    void serviceWithoutTokenSettings_doesNotStart() {
        new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ResourceServerAutoConfiguration.class,
                        JacksonAutoConfiguration.class, ServletWebSecurityAutoConfiguration.class))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void nonWebApplication_getsNothing() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(ResourceServerAutoConfiguration.class))
                .run(context -> assertThat(context).doesNotHaveBean(JwtDecoder.class)
                        .doesNotHaveBean(SecurityFilterChain.class));
    }

    @Configuration(proxyBeanMethods = false)
    static class OwnDecoder {

        static final JwtDecoder DECODER = NimbusJwtDecoder.withJwkSetUri("http://keycloak.test/own/certs").build();

        @Bean
        JwtDecoder ownDecoder() {
            return DECODER;
        }
    }
}
