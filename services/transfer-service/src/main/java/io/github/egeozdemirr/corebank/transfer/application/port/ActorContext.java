package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.SystemActor;
import java.util.function.Supplier;

/**
 * Runs work on behalf of the system. Events published meanwhile carry {@code actor} and {@code correlationId} in
 * their envelope, as a request's events carry its user and correlation id.
 */
public interface ActorContext {

    <T> T runAs(SystemActor actor, String correlationId, Supplier<T> work);
}
