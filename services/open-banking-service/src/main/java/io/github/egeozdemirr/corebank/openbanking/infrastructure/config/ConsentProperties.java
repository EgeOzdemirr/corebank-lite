package io.github.egeozdemirr.corebank.openbanking.infrastructure.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Time limits of consents (ADR-0026).
 *
 * @param authorisationWindow how long a received consent waits for the customer's answer
 * @param maximumValidity     the longest validity a third party may ask for
 */
@ConfigurationProperties("corebank.consents")
record ConsentProperties(Duration authorisationWindow, Duration maximumValidity) {
}
