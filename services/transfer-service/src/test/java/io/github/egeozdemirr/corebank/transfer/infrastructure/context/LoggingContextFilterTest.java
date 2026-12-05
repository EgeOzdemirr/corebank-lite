package io.github.egeozdemirr.corebank.transfer.infrastructure.context;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import jakarta.servlet.GenericServlet;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class LoggingContextFilterTest {

    private static final String LEGACY_ACTOR_HEADER = "X-Actor-User-Id";

    private final LoggingContextFilter filter = new LoggingContextFilter();

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void actorComesFromTheAuthenticatedRequester_andIsClearedAfterwards() throws ServletException, IOException {
        authenticateAs("a1000000-0000-4000-8000-000000000001");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(LoggingContextFilter.CORRELATION_ID_HEADER, "trace-9");

        Map<String, String> seenDuringRequest = mdcSeenDuring(request, new MockHttpServletResponse());

        assertThat(seenDuringRequest)
                .containsEntry(MdcRequestContext.CORRELATION_ID_KEY, "trace-9")
                .containsEntry(MdcRequestContext.ACTOR_USER_ID_KEY, "a1000000-0000-4000-8000-000000000001");
        assertThat(MDC.get(MdcRequestContext.CORRELATION_ID_KEY)).isNull();
        assertThat(MDC.get(MdcRequestContext.ACTOR_USER_ID_KEY)).isNull();
    }

    @Test
    void actorHeaderIsIgnored() throws ServletException, IOException {
        authenticateAs("a1000000-0000-4000-8000-000000000003");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(LEGACY_ACTOR_HEADER, "someone-else");

        assertThat(mdcSeenDuring(request, new MockHttpServletResponse()))
                .containsEntry(MdcRequestContext.ACTOR_USER_ID_KEY, "a1000000-0000-4000-8000-000000000003");
    }

    @Test
    void withoutAuthentication_noActorIsSet_evenIfTheHeaderClaimsOne() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(LEGACY_ACTOR_HEADER, "checker-2");

        assertThat(mdcSeenDuring(request, new MockHttpServletResponse()))
                .doesNotContainKey(MdcRequestContext.ACTOR_USER_ID_KEY);
    }

    @Test
    void nonRequesterPrincipal_setsNoActor() throws ServletException, IOException {
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("plain-user", "n/a"));

        assertThat(mdcSeenDuring(new MockHttpServletRequest(), new MockHttpServletResponse()))
                .doesNotContainKey(MdcRequestContext.ACTOR_USER_ID_KEY);
    }

    @Test
    void unsafeCorrelationId_isReplacedAndEchoed() throws ServletException, IOException {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(LoggingContextFilter.CORRELATION_ID_HEADER, "<script>");
        MockHttpServletResponse response = new MockHttpServletResponse();

        String correlationId = mdcSeenDuring(request, response).get(MdcRequestContext.CORRELATION_ID_KEY);

        assertThat(UUID.fromString(correlationId)).isNotNull();
        assertThat(response.getHeader(LoggingContextFilter.CORRELATION_ID_HEADER)).isEqualTo(correlationId);
    }

    private static void authenticateAs(String actor) {
        Requester requester = new Requester(new UserId(actor), new CustomerId(UUID.randomUUID()), false);
        TestingAuthenticationToken authentication = new TestingAuthenticationToken(requester, "n/a", List.of());
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }

    private Map<String, String> mdcSeenDuring(MockHttpServletRequest request, MockHttpServletResponse response)
            throws ServletException, IOException {
        Map<String, String> seen = new HashMap<>();
        GenericServlet recorder = new GenericServlet() {
            @Override
            public void service(ServletRequest servletRequest, ServletResponse servletResponse) {
                seen.putAll(MDC.getCopyOfContextMap());
            }
        };
        filter.doFilter(request, response, new MockFilterChain(recorder));
        return seen;
    }
}
