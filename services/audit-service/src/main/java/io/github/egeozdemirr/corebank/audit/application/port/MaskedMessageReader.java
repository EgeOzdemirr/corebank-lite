package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import java.util.Optional;

/**
 * Reads an audit record's message for a viewer: decrypted if it is stored encrypted (ADR-0014), with every personal
 * value masked by {@code PersonalDataMask} (ADR-0021). The unmasked message never leaves the implementation.
 */
public interface MaskedMessageReader {

    /** The masked message, or empty when it cannot be decrypted or parsed. */
    Optional<String> maskedMessageOf(AuditRecord record);
}
