package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How open-banking-service asks transfer-service for a payment's transfer (ADR-0026).
 *
 * @param callDeadline longest a single call may take; the customer waits for it. A call past it leaves the payment
 *                     AUTHORISING for the recovery, so it must stay below
 *                     {@code corebank.payments.transfer-recovery-after}
 */
@ConfigurationProperties("corebank.transfer-service")
public record TransferServiceProperties(Duration callDeadline) {

    public TransferServiceProperties {
        Objects.requireNonNull(callDeadline, "callDeadline");
    }
}
