package io.github.egeozdemirr.corebank.openbanking.infrastructure.context;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    @Test
    void safeCorrelationId_isKeptForTheRequestAndEchoed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER, "gateway-1:abc");
        MockHttpServletResponse response = new MockHttpServletResponse();

        String seen = runThrough(request, response);

        assertThat(seen).isEqualTo("gateway-1:abc");
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo("gateway-1:abc");
        assertThat(MDC.get(MdcRequestContext.CORRELATION_ID_KEY)).as("removed after the request").isNull();
    }

    @Test
    void unsafeCorrelationId_isReplaced() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(CorrelationIdFilter.HEADER, "line\nbreak");
        MockHttpServletResponse response = new MockHttpServletResponse();

        String seen = runThrough(request, response);

        assertThat(seen).isNotBlank().doesNotContain("\n");
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(seen);
    }

    @Test
    void missingCorrelationId_getsANewOne() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(runThrough(new MockHttpServletRequest(), response)).isNotBlank();
    }

    private String runThrough(MockHttpServletRequest request, MockHttpServletResponse response) throws Exception {
        AtomicReference<String> seen = new AtomicReference<>();
        filter.doFilter(request, response, new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest servletRequest,
                                 jakarta.servlet.ServletResponse servletResponse) {
                seen.set(MDC.get(MdcRequestContext.CORRELATION_ID_KEY));
            }
        });
        return seen.get();
    }
}
