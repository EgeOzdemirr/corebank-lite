package io.github.egeozdemirr.corebank.openbanking.infrastructure.config;

import io.github.egeozdemirr.corebank.openbanking.application.PaymentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import java.time.Clock;
import java.time.Duration;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({ConsentProperties.class, PaymentProperties.class})
class ApplicationConfig {

    /** UTC, ticking in microseconds like PostgreSQL's timestamps, so a stored instant reads back unchanged. */
    @Bean
    Clock clock() {
        return Clock.tick(Clock.systemUTC(), Duration.of(1, ChronoUnit.MICROS));
    }

    /** The service does not start with missing, non-positive or inconsistent limits. */
    @Bean
    ConsentRules consentRules(ConsentProperties properties) {
        return new ConsentRules(properties.authorisationWindow(), properties.maximumValidity());
    }

    /** A customer gets as long to answer a payment as a consent. */
    @Bean
    PaymentRules paymentRules(ConsentProperties consents, PaymentProperties payments) {
        return new PaymentRules(consents.authorisationWindow(), payments.transferRecoveryAfter());
    }
}
