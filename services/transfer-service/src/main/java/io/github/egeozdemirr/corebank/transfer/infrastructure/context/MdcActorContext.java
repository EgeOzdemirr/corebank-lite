package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import io.github.egeozdemirr.corebank.transfer.application.SystemActor;
import io.github.egeozdemirr.corebank.transfer.application.port.ActorContext;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

/**
 * Puts the acting system or person (and a system's correlation id) into the logging context for the duration of the
 * work, where {@link MdcRequestContext} reads them for the outbox; whatever was there before is restored afterwards.
 */
@Component
class MdcActorContext implements ActorContext {

    @Override
    public <T> T runAs(SystemActor actor, String correlationId, Supplier<T> work) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        MDC.put(MdcRequestContext.ACTOR_USER_ID_KEY, actor.principal());
        MDC.put(MdcRequestContext.CORRELATION_ID_KEY, correlationId);
        try {
            return work.get();
        } finally {
            restore(previous);
        }
    }

    @Override
    public <T> T runFor(UserId user, Supplier<T> work) {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        MDC.put(MdcRequestContext.ACTOR_USER_ID_KEY, user.value());
        try {
            return work.get();
        } finally {
            restore(previous);
        }
    }

    private static void restore(Map<String, String> previous) {
        if (previous == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(previous);
        }
    }
}
