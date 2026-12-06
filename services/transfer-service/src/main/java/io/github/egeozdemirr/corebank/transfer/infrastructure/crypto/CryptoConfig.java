package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.aead.AeadConfig2026;
import com.google.crypto.tink.prf.PrfConfig2026;
import com.google.crypto.tink.prf.PrfSet;
import java.security.GeneralSecurityException;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Field encryption and the idempotency store's keyed hash (ADR-0014). The keys are read and checked when the context
 * starts, so a missing or malformed key stops the service instead of failing the first request.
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
        try {
            return new FieldCipher(keys.fieldEncryptionKeys().getPrimitive(AeadConfig2026.get(), Aead.class));
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException("The field encryption keys cannot encrypt", failure);
        }
    }

    @Bean
    KeyedHash idempotencyHash(KeyMaterialSource keys) {
        try {
            return new KeyedHash(keys.idempotencyHmacKey().getPrimitive(PrfConfig2026.get(), PrfSet.class));
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException("The idempotency HMAC key cannot compute a hash", failure);
        }
    }
}
