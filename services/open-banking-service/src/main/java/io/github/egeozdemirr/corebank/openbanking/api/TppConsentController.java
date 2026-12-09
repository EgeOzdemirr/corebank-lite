package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.Caller;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentQueryService;
import io.github.egeozdemirr.corebank.openbanking.application.RequestConsentCommand;
import io.github.egeozdemirr.corebank.openbanking.application.RequestConsentService;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The third party's side of the consent API (ADR-0026): ask a customer for a consent, then follow its status. */
@RestController
@RequestMapping(TppConsentController.PATH)
public class TppConsentController {

    static final String PATH = "/api/v1/open-banking/consents";

    private final RequestConsentService requests;
    private final ConsentQueryService queries;

    public TppConsentController(RequestConsentService requests, ConsentQueryService queries) {
        this.requests = requests;
        this.queries = queries;
    }

    @PostMapping
    public ResponseEntity<ConsentResponse> requestConsent(@AuthenticationPrincipal Caller caller,
                                                          @Valid @RequestBody RequestConsentRequest body) {
        Consent consent = requests.request(new RequestConsentCommand(caller.requireTpp(),
                new CustomerId(body.customerId()), body.scopes(),
                body.accountIds().stream().map(AccountId::new).toList(), body.validUntil()));
        return ResponseEntity.created(URI.create(PATH + "/" + consent.id())).body(ConsentResponse.from(consent));
    }

    /** Another third party's consent answers 404, as one that does not exist. */
    @GetMapping("/{consentId}")
    public ConsentResponse getConsent(@AuthenticationPrincipal Caller caller, @PathVariable UUID consentId) {
        return ConsentResponse.from(queries.getForTpp(new ConsentId(consentId), caller.requireTpp()));
    }
}
