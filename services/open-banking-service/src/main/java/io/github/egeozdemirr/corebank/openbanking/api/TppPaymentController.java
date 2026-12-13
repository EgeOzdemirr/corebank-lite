package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.Caller;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentReceipt;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentStatusService;
import io.github.egeozdemirr.corebank.openbanking.application.RequestPaymentCommand;
import io.github.egeozdemirr.corebank.openbanking.application.RequestPaymentService;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.Creditor;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CreditorIban;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CreditorName;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentIdempotencyKey;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The third party's side of payment initiation (ADR-0026): initiate a payment under a consent, then follow it and its
 * transfer. A repeated request with the same {@code Idempotency-Key} answers 200 with the payment the first one
 * created (201).
 */
@RestController
@RequestMapping(TppPaymentController.PATH)
public class TppPaymentController {

    static final String PATH = "/api/v1/open-banking/payments";
    static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

    private final RequestPaymentService requests;
    private final PaymentStatusService statuses;

    public TppPaymentController(RequestPaymentService requests, PaymentStatusService statuses) {
        this.requests = requests;
        this.statuses = statuses;
    }

    @PostMapping
    public ResponseEntity<TppPaymentResponse> requestPayment(@AuthenticationPrincipal Caller caller,
                                                             @RequestHeader(IDEMPOTENCY_KEY_HEADER) String key,
                                                             @Valid @RequestBody RequestPaymentRequest body) {
        PaymentReceipt receipt = requests.request(new RequestPaymentCommand(caller.requireTpp(),
                new PaymentIdempotencyKey(key), new ConsentId(body.consentId()), new AccountId(body.debtorAccountId()),
                new Creditor(new CreditorIban(body.creditorIban()), new CreditorName(body.creditorName())),
                body.amount().toAmount()));
        TppPaymentResponse response = TppPaymentResponse.from(receipt.payment());
        if (!receipt.created()) {
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.created(URI.create(PATH + "/" + receipt.payment().id())).body(response);
    }

    /** Another third party's payment answers 404, as one that does not exist. */
    @GetMapping("/{paymentId}")
    public TppPaymentResponse getPayment(@AuthenticationPrincipal Caller caller, @PathVariable UUID paymentId) {
        return TppPaymentResponse.from(statuses.getForTpp(new PaymentId(paymentId), caller.requireTpp()));
    }
}
