package io.github.egeozdemirr.corebank.openbanking.api;

import io.github.egeozdemirr.corebank.openbanking.application.Caller;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentAnswerService;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentQueryService;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.PaymentId;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The customer's side of payment initiation (ADR-0026): the payments third parties asked of them, with amount and
 * payee, and their answers. The customer is the token's {@code customer_id}; another customer's payment answers 404.
 * Authorising answers once transfer-service did: AUTHORISED with the transfer, FAILED with its refusal code, or
 * AUTHORISING while its answer is unknown.
 */
@RestController
@RequestMapping("/api/v1/open-banking/customer/payments")
public class CustomerPaymentController {

    private final PaymentQueryService queries;
    private final PaymentAnswerService answers;

    public CustomerPaymentController(PaymentQueryService queries, PaymentAnswerService answers) {
        this.queries = queries;
        this.answers = answers;
    }

    @GetMapping
    public List<CustomerPaymentResponse> listPayments(@AuthenticationPrincipal Caller caller) {
        return queries.listForCustomer(caller.requireCustomer()).stream().map(CustomerPaymentResponse::from).toList();
    }

    @GetMapping("/{paymentId}")
    public CustomerPaymentResponse getPayment(@AuthenticationPrincipal Caller caller, @PathVariable UUID paymentId) {
        return CustomerPaymentResponse.from(queries.getForCustomer(new PaymentId(paymentId), caller.requireCustomer()));
    }

    @PostMapping("/{paymentId}/authorisation")
    public CustomerPaymentResponse authorise(@AuthenticationPrincipal Caller caller, @PathVariable UUID paymentId) {
        return CustomerPaymentResponse.from(answers.authorise(new PaymentId(paymentId),
                caller.requireCustomerLogin()));
    }

    @PostMapping("/{paymentId}/rejection")
    public CustomerPaymentResponse reject(@AuthenticationPrincipal Caller caller, @PathVariable UUID paymentId) {
        return CustomerPaymentResponse.from(answers.reject(new PaymentId(paymentId), caller.requireCustomer()));
    }
}
