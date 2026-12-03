package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RequestContextHeaderFilterTest {

    private final RequestContextHeaderFilter filter = new RequestContextHeaderFilter();

    @Test
    void userHeader_becomesTheActor() throws Exception {
        assertThat(actorSeenFor("checker-1")).isEqualTo("checker-1");
    }

    /** A caller cannot make the outbox attribute its request to the system (ADR-0008). */
    @Test
    void systemHeader_isTreatedAsAnonymous() throws Exception {
        assertThat(actorSeenFor("system:approval-expiry")).isEqualTo(RequestContextHeaderFilter.ANONYMOUS_ACTOR);
    }

    @Test
    void unsafeHeader_isTreatedAsAnonymous() throws Exception {
        assertThat(actorSeenFor("maker\nforged")).isEqualTo(RequestContextHeaderFilter.ANONYMOUS_ACTOR);
    }

    private String actorSeenFor(String headerValue) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(RequestContextHeaderFilter.ACTOR_USER_ID_HEADER, headerValue);
        AtomicReference<String> seen = new AtomicReference<>();
        filter.doFilter(request, new MockHttpServletResponse(),
                (servletRequest, servletResponse) -> seen.set(MDC.get(MdcRequestContext.ACTOR_USER_ID_KEY)));
        return seen.get();
    }
}
