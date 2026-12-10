package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.SystemActor;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.function.Supplier;

/**
 * Runs work on behalf of someone other than the request's authenticated caller. Events published meanwhile carry
 * that actor in their envelope, as a request's events carry its user.
 */
public interface ActorContext {

    /** Work of the system, with the job's own correlation id. */
    <T> T runAs(SystemActor actor, String correlationId, Supplier<T> work);

    /**
     * Work for a person whose request a service relays (ADR-0026): the caller is the service, but the customer who
     * authorised the payment acted. The request's correlation id is kept.
     */
    <T> T runFor(UserId user, Supplier<T> work);
}
