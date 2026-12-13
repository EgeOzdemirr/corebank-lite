package io.github.egeozdemirr.corebank.openbanking.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Encryption of a payment's payee (ADR-0014, ADR-0026). The keys are read and checked when the context starts, so a
 * missing or malformed key stops the service instead of failing the first payment. Outbox messages stay plain: the
 * payment events hold identifiers only.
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
