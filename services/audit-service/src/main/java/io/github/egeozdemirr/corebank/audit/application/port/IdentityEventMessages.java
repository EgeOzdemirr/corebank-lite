package io.github.egeozdemirr.corebank.audit.application.port;

import io.github.egeozdemirr.corebank.audit.domain.identity.IdentityEvent;
import io.github.egeozdemirr.corebank.audit.domain.identity.MissingEvents;
import io.github.egeozdemirr.corebank.audit.domain.trail.EventEnvelope;

/** Writes what the identity provider recorded as messages of the form every other record's has. */
public interface IdentityEventMessages {

    String messageOf(EventEnvelope envelope, IdentityEvent event);

    String messageOf(EventEnvelope envelope, MissingEvents missing);
}
