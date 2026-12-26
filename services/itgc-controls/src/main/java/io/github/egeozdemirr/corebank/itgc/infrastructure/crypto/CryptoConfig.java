package io.github.egeozdemirr.corebank.itgc.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Encryption of the evidence packs' keys (ADR-0014, ADR-0034). The keys that encrypt them are read and checked when the
 * context starts, so a missing or malformed one stops the service instead of failing the first pack.
 */
@Configuration
@EnableConfigurationProperties(CryptoProperties.class)
class CryptoConfig {

    @Bean
    KeyMaterialSource keyMaterialSource(CryptoProperties properties) {
        return new EnvironmentKeyMaterialSource(properties);
    }

    @Bean
    FieldCipher fieldCipher(KeyMaterialSource keys) {
        return FieldCipher.fromKeyset(keys.fieldEncryptionKeys(), CryptoProperties.FIELD_KEYS);
    }
}
