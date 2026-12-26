package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.AccountInformationService;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentAnswerService;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentQueryService;
import io.github.egeozdemirr.corebank.openbanking.application.ConsentRecorder;
import io.github.egeozdemirr.corebank.openbanking.application.InformationReadRecorder;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentAnswerService;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentQueryService;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentRecorder;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentRules;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentStatusService;
import io.github.egeozdemirr.corebank.openbanking.application.PaymentTransferStep;
import io.github.egeozdemirr.corebank.openbanking.application.RequestConsentService;
import io.github.egeozdemirr.corebank.openbanking.application.RequestPaymentService;
import io.github.egeozdemirr.corebank.openbanking.application.port.InformationReadMetrics;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.infrastructure.security.SecurityConfig;
import io.github.egeozdemirr.corebank.security.ProblemDetailSecurityHandler;
import io.github.egeozdemirr.corebank.security.TokenProperties;
import java.time.Duration;
import java.time.Instant;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;

/**
 * For {@code @WebMvcTest} slices of the consent API: the production HTTP security, and the real use cases over
 * in-memory ports, so a test drives the API as a client would and reads the outcome from the fakes.
 */
@TestConfiguration(proxyBeanMethods = false)
@EnableConfigurationProperties(TokenProperties.class)
@Import({SecurityConfig.class, ProblemDetailSecurityHandler.class, TestTokenConfiguration.class,
        ConsentRecorder.class, ConsentQueryService.class, RequestConsentService.class, ConsentAnswerService.class,
        AccountInformationService.class, InformationReadRecorder.class, PaymentRecorder.class,
        PaymentQueryService.class, PaymentTransferStep.class, RequestPaymentService.class, PaymentAnswerService.class,
        PaymentStatusService.class})
@ComponentScan(basePackageClasses = SecurityConfig.class, useDefaultFilters = false,
        includeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = ".*CallerTokenConverter"))
public class ConsentApiTestConfiguration {

    public static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");

    @Bean
    InMemoryConsents inMemoryConsents() {
        return new InMemoryConsents();
    }

    @Bean
    RecordingConsentEvents recordingConsentEvents() {
        return new RecordingConsentEvents();
    }

    @Bean
    FakeAccountDirectory fakeAccountDirectory() {
        return new FakeAccountDirectory();
    }

    @Bean
    FakeAccountInformation fakeAccountInformation() {
        return new FakeAccountInformation();
    }

    @Bean
    RecordingInformationReads recordingInformationReads() {
        return new RecordingInformationReads();
    }

    @Bean
    InformationReadMetrics uncountedReads() {
        return (resource, outcome) -> { };
    }

    @Bean
    MutableClock testClock() {
        return new MutableClock(NOW);
    }

    @Bean
    ConsentRules consentRules() {
        return new ConsentRules(Duration.ofMinutes(15), Duration.ofDays(90));
    }

    @Bean
    InMemoryPayments inMemoryPayments() {
        return new InMemoryPayments();
    }

    @Bean
    RecordingPaymentEvents recordingPaymentEvents() {
        return new RecordingPaymentEvents();
    }

    @Bean
    FakeTransferInitiation fakeTransferInitiation() {
        return new FakeTransferInitiation();
    }

    @Bean
    PaymentRules paymentRules() {
        return new PaymentRules(Duration.ofMinutes(15), Duration.ofMinutes(1));
    }
}
