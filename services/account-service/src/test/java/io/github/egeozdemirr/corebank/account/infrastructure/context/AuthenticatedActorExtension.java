package io.github.egeozdemirr.corebank.account.infrastructure.context;

import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.MDC;

/**
 * For tests that call use cases directly instead of over HTTP: puts an actor into the logging context the way
 * {@link LoggingContextFilter} does for an authenticated request, since there is no fallback actor (ADR-0012).
 */
public class AuthenticatedActorExtension implements BeforeEachCallback, AfterEachCallback {

    public static final String ACTOR = "a1000000-0000-4000-8000-000000000006";

    @Override
    public void beforeEach(ExtensionContext context) {
        MDC.put(MdcRequestContext.ACTOR_USER_ID_KEY, ACTOR);
    }

    @Override
    public void afterEach(ExtensionContext context) {
        MDC.remove(MdcRequestContext.ACTOR_USER_ID_KEY);
    }
}
