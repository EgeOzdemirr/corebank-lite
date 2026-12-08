package io.github.egeozdemirr.corebank.crypto;

import com.google.crypto.tink.KeysetHandle;
import com.google.crypto.tink.prf.PrfConfig2026;
import com.google.crypto.tink.prf.PrfSet;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Keyed, deterministic tag of a value (HMAC-SHA256, ADR-0014): equal values have equal tags, so rows can be found and
 * compared without decrypting them, while a tag cannot be reversed or recomputed without the key. A plain hash would
 * not do for values with few possibilities: there are only about 10^9 TCKNs, and a transfer request has few unknowns,
 * so their hashes could be matched by trying candidates. account-service uses it as the TCKN's blind index,
 * transfer-service to name idempotency records and fingerprint requests (ADR-0006).
 */
public final class KeyedHash {

    /** Full HMAC-SHA256 output. */
    public static final int LENGTH_BYTES = 32;

    private final PrfSet prf;

    private KeyedHash(PrfSet prf) {
        this.prf = prf;
    }

    /**
     * A keyed hash with this key.
     *
     * @param keyName the setting the key comes from, for the message if it cannot compute a hash
     */
    public static KeyedHash fromKeyset(KeysetHandle key, String keyName) {
        Objects.requireNonNull(key, "key");
        try {
            return new KeyedHash(key.getPrimitive(PrfConfig2026.get(), PrfSet.class));
        } catch (GeneralSecurityException failure) {
            throw new KeyConfigurationException(keyName + " cannot compute a hash", failure);
        }
    }

    public byte[] of(String value) {
        Objects.requireNonNull(value, "value");
        try {
            return prf.computePrimary(value.getBytes(StandardCharsets.UTF_8), LENGTH_BYTES);
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot compute the keyed hash", failure);
        }
    }

    /** As {@link #of(String)}, in lower-case hexadecimal, for names and text fields. */
    public String hexOf(String value) {
        return HexFormat.of().formatHex(of(value));
    }
}
