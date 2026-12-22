package io.github.egeozdemirr.corebank.aml.infrastructure.context;

import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Takes the correlation id from the current request's {@code X-Correlation-Id}, which the gateway sets (ADR-0019). A
 * missing or unsafe value is replaced by a new id, so nobody can put arbitrary text into an event; so is that of work
 * outside a request. The id is not put into the logging context: this service's log lines carry no request data.
 */
@Component
class HttpRequestContext implements RequestContext {

    static final String HEADER = "X-Correlation-Id";
    private static final Pattern SAFE_VALUE = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    public String correlationId() {
        return Optional.ofNullable(RequestContextHolder.getRequestAttributes())
                .filter(ServletRequestAttributes.class::isInstance)
                .map(ServletRequestAttributes.class::cast)
                .map(attributes -> attributes.getRequest().getHeader(HEADER))
                .filter(received -> SAFE_VALUE.matcher(received).matches())
                .orElseGet(() -> UUID.randomUUID().toString());
    }
}
