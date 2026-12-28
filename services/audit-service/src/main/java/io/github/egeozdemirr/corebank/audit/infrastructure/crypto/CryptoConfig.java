package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Encryption of the audit records' messages (ADR-0014) and the subjects' keyed hash (ADR-0039). The keys are read and
 * checked when the context starts, so a missing or malformed key stops the service instead of failing the first event.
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

    /** Records are found by the keyed hash of what they are about, never by an id in the table (ADR-0039). */
    @Bean
    KeyedHash subjectIndex(KeyMaterialSource keys) {
        return KeyedHash.fromKeyset(keys.subjectIndexKey(), CryptoProperties.SUBJECT_INDEX_KEY);
    }
}
