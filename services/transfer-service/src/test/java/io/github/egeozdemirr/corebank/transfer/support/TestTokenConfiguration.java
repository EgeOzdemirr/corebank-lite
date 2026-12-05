package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.transfer.infrastructure.security.TokenProperties;
import io.github.egeozdemirr.corebank.transfer.infrastructure.security.TokenRules;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

/**
 * Trusts the {@link TestTokens} key instead of fetching the realm's keys; the claim checks stay the production ones.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestTokenConfiguration {

    @Bean
    @Primary
    JwtDecoder testJwtDecoder(TokenProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(TestTokens.publicKey()).build();
        decoder.setJwtValidator(TokenRules.validator(properties));
        return decoder;
    }
}
