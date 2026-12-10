package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.application.SystemActor;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class MdcActorContextTest {

    private final MdcActorContext actorContext = new MdcActorContext();
    private final MdcRequestContext requestContext = new MdcRequestContext();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void workRunsAsTheSystemActorUnderTheGivenCorrelationId() {
        String seen = actorContext.runAs(SystemActor.APPROVAL_EXPIRY, "trace-expiry",
                () -> requestContext.actorUserId() + "|" + requestContext.correlationId());

        assertThat(seen).isEqualTo("system:approval-expiry|trace-expiry");
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }

    @Test
    void previousContext_isRestoredEvenWhenTheWorkFails() {
        MDC.put(MdcRequestContext.ACTOR_USER_ID_KEY, "checker-1");
        MDC.put(MdcRequestContext.CORRELATION_ID_KEY, "trace-request");

        assertThatThrownBy(() -> actorContext.runAs(SystemActor.APPROVAL_EXPIRY, "trace-expiry", () -> {
            throw new IllegalStateException("work failed");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(requestContext.actorUserId()).isEqualTo("checker-1");
        assertThat(requestContext.correlationId()).isEqualTo("trace-request");
    }

    /** A relayed payment's events name the customer who acted; the request's correlation id stays (ADR-0026). */
    @Test
    void workForAPerson_namesThePersonAndKeepsTheCorrelationId() {
        MDC.put(MdcRequestContext.CORRELATION_ID_KEY, "trace-relay");

        String seen = actorContext.runFor(new UserId("customer-user-1"),
                () -> requestContext.actorUserId() + "|" + requestContext.correlationId());

        assertThat(seen).isEqualTo("customer-user-1|trace-relay");
        assertThat(requestContext.actorUserId()).isEqualTo("system:unattributed");
        assertThat(requestContext.correlationId()).isEqualTo("trace-relay");
    }

    /** Work outside a request and outside a named system actor is still the system's, never a user's. */
    @Test
    void workWithoutAnyContext_isAttributedToTheUnnamedSystem() {
        assertThat(requestContext.actorUserId()).isEqualTo("system:unattributed");
    }
}
