package io.github.egeozdemirr.corebank.account.infrastructure.crypto;

import com.google.crypto.tink.prf.PrfSet;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Objects;

/**
 * Keyed, deterministic tag of a TCKN (HMAC-SHA256, ADR-0014): equal TCKNs have equal tags, so rows can be found and
 * compared without decrypting them, while the tag cannot be reversed or recomputed without the key. A plain hash
 * would not do: there are only about 10^9 TCKNs, and all their hashes can be computed in minutes.
 */
public final class BlindIndex {

    /** Full HMAC-SHA256 output. */
    public static final int LENGTH_BYTES = 32;

    private final PrfSet prf;

    BlindIndex(PrfSet prf) {
        this.prf = Objects.requireNonNull(prf, "prf");
    }

    public byte[] of(String value) {
        Objects.requireNonNull(value, "value");
        try {
            return prf.computePrimary(value.getBytes(StandardCharsets.UTF_8), LENGTH_BYTES);
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot compute the blind index", failure);
        }
    }
}
