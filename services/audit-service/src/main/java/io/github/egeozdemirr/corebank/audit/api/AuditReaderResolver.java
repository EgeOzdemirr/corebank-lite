package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.application.AuditReader;
import io.github.egeozdemirr.corebank.audit.domain.viewing.ReadReason;
import java.security.Principal;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import org.springframework.core.MethodParameter;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Who asks for audit records and why (ADR-0021): the token's subject, the query parameter {@value #REASON} and the
 * request's correlation id. Without a reason of the list there is no reader, and the request is answered with 400.
 */
@Component
class AuditReaderResolver implements HandlerMethodArgumentResolver {

    static final String REASON = "reason";
    static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == AuditReader.class;
    }

    @Override
    public AuditReader resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                       NativeWebRequest request, WebDataBinderFactory binderFactory)
            throws ServletRequestBindingException {
        Principal reader = Objects.requireNonNull(request.getUserPrincipal(), "No reader without a token");
        return new AuditReader(reader.getName(), reasonOf(request.getParameter(REASON)),
                correlationIdOf(request.getHeader(CORRELATION_ID_HEADER)));
    }

    private static ReadReason reasonOf(String code) throws ServletRequestBindingException {
        if (code == null) {
            throw new MissingServletRequestParameterException(REASON, ReadReason.class.getSimpleName());
        }
        return Arrays.stream(ReadReason.values()).filter(reason -> reason.name().equals(code)).findFirst()
                .orElseThrow(() -> new ServletRequestBindingException("Not a reason to read audit records"));
    }

    /** The gateway's id; a request that came without a usable one is recorded under a new one. */
    private static String correlationIdOf(String requested) {
        return requested != null && requested.matches(AuditRecordFilterRequest.CORRELATION_ID_FORMAT) ? requested
                : UUID.randomUUID().toString();
    }
}
