package io.github.egeozdemirr.corebank.openbanking.application.port;

import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import java.time.Instant;

/** Publishes every account information read, answered or refused, for the audit trail (ADR-0026). */
public interface InformationReadPublisher {

    /** {@code outcome} is {@link InformationRead#SERVED} or the error code of the refusal. */
    void publish(InformationRead read, String outcome, Instant readAt);
}
