package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Encryption of the audit records' messages (ADR-0014). The keys are read and checked when the context starts, so a
 * missing or malformed key stops the service instead of failing the first event.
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
        return FieldCipher.fromKeyset(keys.payloadEncryptionKeys(), CryptoProperties.PAYLOAD_KEYS);
    }
}
