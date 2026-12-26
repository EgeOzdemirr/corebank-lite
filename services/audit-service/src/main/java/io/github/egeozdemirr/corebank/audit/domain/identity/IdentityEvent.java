package io.github.egeozdemirr.corebank.audit.domain.identity;

import java.time.Instant;
import java.util.UUID;

/** Something the identity provider recorded about access: a login, or a change of who may do what (ADR-0035). */
public sealed interface IdentityEvent permits UserEvent, AdministrationEvent {

    /** The identity provider's own id of the event, which is also the record's: no event is recorded twice. */
    UUID id();

    Instant occurredAt();

    /** The account that acted, or null if nobody is known, as after a login with an unknown user name. */
    String actorId();

    /** Whether the audit trail keeps it. */
    boolean isRecorded();
}
