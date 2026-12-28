package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.trail.StoredPayload;
import java.util.OptionalInt;

/** The keys of the audit records' messages, by id only (ADR-0014). */
public interface PayloadKeys {

    boolean has(int keyId);

    /** The id of the key this message needs and the service does not have; empty if it needs none, or has it. */
    OptionalInt missingFor(StoredPayload payload);
}
