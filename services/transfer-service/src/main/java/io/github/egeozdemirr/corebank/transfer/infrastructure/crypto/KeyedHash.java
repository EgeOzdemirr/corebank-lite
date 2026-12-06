package io.github.egeozdemirr.corebank.transfer.infrastructure.crypto;

import com.google.crypto.tink.prf.PrfSet;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * Keyed, deterministic tag of a value (HMAC-SHA256, ADR-0014): equal values have equal tags, while a tag cannot be
 * reversed or recomputed without the key. The idempotency store names its records and fingerprints requests with it
 * (ADR-0006). A plain hash would not do: a transfer request has few unknowns (two IBANs, a name, an amount), so its
 * hash could be matched by trying candidates.
 */
public final class KeyedHash {

    /** Full HMAC-SHA256 output. */
    public static final int LENGTH_BYTES = 32;

    private final PrfSet prf;

    KeyedHash(PrfSet prf) {
        this.prf = Objects.requireNonNull(prf, "prf");
    }

    public String hexOf(String value) {
        Objects.requireNonNull(value, "value");
        try {
            return HexFormat.of().formatHex(prf.computePrimary(value.getBytes(StandardCharsets.UTF_8), LENGTH_BYTES));
        } catch (GeneralSecurityException failure) {
            throw new FieldProtectionException("Cannot compute the keyed hash", failure);
        }
    }
}
