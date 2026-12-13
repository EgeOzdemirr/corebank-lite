package io.github.egeozdemirr.corebank.openbanking.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * A third party's payment request (ADR-0026): from which of the consent's accounts, to whom and how much. The third
 * party comes from its token and the customer from the consent, never from this body.
 */
public record RequestPaymentRequest(@NotNull UUID consentId, @NotNull UUID debtorAccountId,
                                    @NotBlank String creditorIban, @NotBlank String creditorName,
                                    @NotNull @Valid PaymentAmountRequest amount) {
}
