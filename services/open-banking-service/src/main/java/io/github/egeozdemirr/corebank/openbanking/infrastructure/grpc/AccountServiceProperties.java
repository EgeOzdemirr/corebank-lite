package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How open-banking-service asks account-service about accounts (ADR-0026).
 *
 * @param callDeadline longest a single lookup may take; the customer waits for it
 */
@ConfigurationProperties("corebank.account-service")
public record AccountServiceProperties(Duration callDeadline) {

    public AccountServiceProperties {
        Objects.requireNonNull(callDeadline, "callDeadline");
    }
}
