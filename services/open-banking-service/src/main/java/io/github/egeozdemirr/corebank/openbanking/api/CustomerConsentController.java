package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.Caller;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentAnswerService;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentQueryService;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The customer's side of the consent API (ADR-0026): the consents asked of them, and their answers. The customer is
 * the token's {@code customer_id}; another customer's consent answers 404, as one that does not exist.
 */
@RestController
@RequestMapping("/api/v1/open-banking/customer/consents")
public class CustomerConsentController {

    private final ConsentQueryService queries;
    private final ConsentAnswerService answers;

    public CustomerConsentController(ConsentQueryService queries, ConsentAnswerService answers) {
        this.queries = queries;
        this.answers = answers;
    }

    @GetMapping
    public List<ConsentResponse> listConsents(@AuthenticationPrincipal Caller caller) {
        return queries.listForCustomer(caller.requireCustomer()).stream().map(ConsentResponse::from).toList();
    }

    @GetMapping("/{consentId}")
    public ConsentResponse getConsent(@AuthenticationPrincipal Caller caller, @PathVariable UUID consentId) {
        return ConsentResponse.from(queries.getForCustomer(new ConsentId(consentId), caller.requireCustomer()));
    }

    @PostMapping("/{consentId}/authorisation")
    public ConsentResponse authorise(@AuthenticationPrincipal Caller caller, @PathVariable UUID consentId) {
        return ConsentResponse.from(answers.authorise(new ConsentId(consentId), caller.requireCustomer()));
    }

    @PostMapping("/{consentId}/rejection")
    public ConsentResponse reject(@AuthenticationPrincipal Caller caller, @PathVariable UUID consentId) {
        return ConsentResponse.from(answers.reject(new ConsentId(consentId), caller.requireCustomer()));
    }

    @PostMapping("/{consentId}/revocation")
    public ConsentResponse revoke(@AuthenticationPrincipal Caller caller, @PathVariable UUID consentId) {
        return ConsentResponse.from(answers.revoke(new ConsentId(consentId), caller.requireCustomer()));
    }
}
