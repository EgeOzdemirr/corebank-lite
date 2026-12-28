package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.subject.KeyUsage;
import java.util.Map;

/** What the chain says about destroyed payload keys (ADR-0039). */
public interface DestroyedKeys {

    /** The sequence number of the record of each key's destruction, by the key's id. */
    Map<Integer, Long> recordedDestructions();

    KeyUsage usageOf(int keyId);
}
