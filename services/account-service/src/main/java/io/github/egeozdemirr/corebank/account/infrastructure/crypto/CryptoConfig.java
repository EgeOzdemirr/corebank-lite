package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import io.github.egeozdemirr.corebank.crypto.FieldCipher;
import io.github.egeozdemirr.corebank.crypto.KeyedHash;
import io.github.egeozdemirr.corebank.outbox.OutboxPayloadCodec;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Field encryption and the TCKN blind index (ADR-0014). The keys are read and checked when the context starts, so a
 * missing or malformed key stops the service instead of failing the first request.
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

    /** The TCKN's blind index: a keyed hash, so equal TCKNs are found without decrypting them. */
    @Bean
    KeyedHash tcknBlindIndex(KeyMaterialSource keys) {
        return KeyedHash.fromKeyset(keys.tcknIndexKey(), CryptoProperties.TCKN_INDEX_KEY);
    }

    /**
     * Outbox messages carry names and IBANs, so they are stored only as ciphertext bound to their row (ADR-0014); the
     * relay decrypts them for Kafka, which carries them over TLS to its authorised users (ADR-0025).
     */
    @Bean
    OutboxPayloadCodec outboxPayloadCodec(FieldCipher cipher) {
        return OutboxPayloadCodec.of(
                (message, eventId) -> cipher.encrypt(message, ProtectedColumn.OUTBOX_EVENT_PAYLOAD, eventId),
                (stored, eventId) -> cipher.decrypt(stored, ProtectedColumn.OUTBOX_EVENT_PAYLOAD, eventId));
    }
}
