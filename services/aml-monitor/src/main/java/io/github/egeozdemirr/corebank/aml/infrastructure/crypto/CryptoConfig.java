package io.github.egeozdemirr.corebank.aml.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Encryption of transfers' parties and the IBANs' keyed hash (ADR-0014, ADR-0030). The keys are read and checked when
 * the context starts, so a missing or malformed key stops the service instead of failing the first transfer.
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

    /** IBANs are searched by this keyed hash, never by their value: equal IBANs give equal hashes. */
    @Bean
    KeyedHash ibanIndex(KeyMaterialSource keys) {
        return KeyedHash.fromKeyset(keys.ibanIndexKey(), CryptoProperties.IBAN_INDEX_KEY);
    }
}
