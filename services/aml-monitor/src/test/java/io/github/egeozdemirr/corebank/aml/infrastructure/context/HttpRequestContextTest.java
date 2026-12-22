package io.github.egeozdemirr.corebank.aml.infrastructure.context;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** An event names the request that caused it by the gateway's correlation id, and never by arbitrary text. */
class HttpRequestContextTest {

    private final HttpRequestContext context = new HttpRequestContext();

    @AfterEach
    void endRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void theGatewaysId_isTaken() {
        receive("0af7651916cd43dd-1");

        assertThat(context.correlationId()).isEqualTo("0af7651916cd43dd-1");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "two words", "line\nbreak", "{\"name\":\"x\"}"})
    void anUnsafeId_isReplaced(String received) {
        receive(received);

        assertThat(UUID.fromString(context.correlationId())).isNotNull();
    }

    @Test
    void workOutsideARequest_andARequestWithoutAnId_getANewOne() {
        assertThat(UUID.fromString(context.correlationId())).isNotNull();

        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(new MockHttpServletRequest()));

        assertThat(UUID.fromString(context.correlationId())).isNotNull();
    }

    private static void receive(String correlationId) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpRequestContext.HEADER, correlationId);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
