package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.subject.KeyUsage;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;

/** Writes the message of the record that a payload key was destroyed. */
public interface DestroyedKeyMessages {

    String messageOf(EventEnvelope envelope, int keyId, KeyUsage usage);
}
