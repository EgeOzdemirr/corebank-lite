package io.github.egeozdemirr.corebank.transfer.api;

import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.application.Viewer;
import io.github.egeozdemirr.corebank.transfer.domain.viewing.ViewReason;
import java.util.Arrays;
import org.springframework.core.MethodParameter;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Who looks at transfers or reversals and why (ADR-0037): the token's {@link Requester} and the query parameter
 * {@value #REASON}. A reviewer without a reason of the list is answered with 400; everybody else's parameter is
 * ignored.
 */
@Component
class ViewerResolver implements HandlerMethodArgumentResolver {

    static final String REASON = "reason";
    static final String REASON_DESCRIPTION = "Why staff look; a reviewer (TRANSFER_APPROVE or TRANSFER_REVERSE) has to "
            + "give it, and the view is recorded with it. TRANSACTION_REVIEW for the approval queues. Ignored for a "
            + "customer.";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType() == Viewer.class;
    }

    @Override
    public Viewer resolveArgument(MethodParameter parameter, ModelAndViewContainer container,
                                  NativeWebRequest request, WebDataBinderFactory binderFactory)
            throws ServletRequestBindingException {
        if (request.getUserPrincipal() instanceof Authentication authentication
                && authentication.getPrincipal() instanceof Requester requester) {
            return new Viewer(requester, requester.reviewer() ? reasonOf(request.getParameter(REASON)) : null);
        }
        throw new IllegalStateException("No viewer without a token");
    }

    private static ViewReason reasonOf(String code) throws ServletRequestBindingException {
        if (code == null) {
            throw new MissingServletRequestParameterException(REASON, ViewReason.class.getSimpleName());
        }
        return Arrays.stream(ViewReason.values()).filter(reason -> reason.name().equals(code)).findFirst()
                .orElseThrow(() -> new ServletRequestBindingException("Not a reason to look at transfers"));
    }
}
