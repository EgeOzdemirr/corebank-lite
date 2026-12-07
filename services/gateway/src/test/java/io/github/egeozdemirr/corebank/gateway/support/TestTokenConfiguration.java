package io.github.egeozdemirr.corebank.gateway.support;

import io.github.egeozdemirr.corebank.gateway.infrastructure.security.TokenProperties;
import io.github.egeozdemirr.corebank.gateway.infrastructure.security.TokenRules;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;

/**
 * Trusts the {@link TestTokens} key instead of fetching the realm's keys; the claim checks stay the production ones.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestTokenConfiguration {

    @Bean
    @Primary
    ReactiveJwtDecoder testJwtDecoder(TokenProperties properties) {
        NimbusReactiveJwtDecoder decoder = NimbusReactiveJwtDecoder.withPublicKey(TestTokens.publicKey()).build();
        decoder.setJwtValidator(TokenRules.validator(properties));
        return decoder;
    }
}
