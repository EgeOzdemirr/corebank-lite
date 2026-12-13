package io.github.egeozdemirr.corebank.openbanking.infrastructure.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Payments (ADR-0026). Their authorisation window is the consents' ({@code corebank.consents.authorisation-window}).
 *
 * @param transferRecoveryAfter how long an AUTHORISING payment is left to the request that asked transfer-service
 *                              before the job asks again
 */
@ConfigurationProperties("corebank.payments")
record PaymentProperties(Duration transferRecoveryAfter) {
}
