package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.viewing.ViewReason;
import io.github.egeozdemirr.corebank.aml.domain.viewing.Viewer;
import java.util.Arrays;
import java.util.Optional;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Who looks and why (ADR-0038): the token's user and the query parameter {@value #REASON}. A code that is not on the
 * list is answered with 400 here; whether a reason is needed, and who may give which, is the domain's rule.
 */
@Component
class ViewerResolver implements HandlerMethodArgumentResolver {

    static final String REASON = "reason";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == Viewer.class;
    }

    @Override
    public Viewer resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                  NativeWebRequest request, WebDataBinderFactory binderFactory)
            throws ServletRequestBindingException {
        if (request.getUserPrincipal() instanceof Authentication caller) {
            return new Viewer(new StaffId(caller.getName()), DataReaders.isAuditor(caller),
                    reasonOf(request.getParameter(REASON)));
        }
        throw new IllegalStateException("No viewer without a token");
    }

    private static Optional<ViewReason> reasonOf(String code) throws ServletRequestBindingException {
        Optional<ViewReason> reason = Arrays.stream(ViewReason.values()).filter(known -> known.name().equals(code))
                .findFirst();
        if (code != null && reason.isEmpty()) {
            throw new ServletRequestBindingException("Not a reason to look at the monitoring's data");
        }
        return reason;
    }
}
