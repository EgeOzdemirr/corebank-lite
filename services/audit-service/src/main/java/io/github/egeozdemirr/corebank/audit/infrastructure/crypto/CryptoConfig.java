package io.github.egeozdemirr.corebank.audit.infrastructure.crypto;

import com.google.crypto.tink.Aead;
import com.google.crypto.tink.aead.AeadConfig2026;
import java.security.GeneralSecurityException;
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
        try {
            return new FieldCipher(keys.payloadEncryptionKeys().getPrimitive(AeadConfig2026.get(), Aead.class));
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException("The payload encryption keys cannot encrypt", failure);
        }
    }
}
