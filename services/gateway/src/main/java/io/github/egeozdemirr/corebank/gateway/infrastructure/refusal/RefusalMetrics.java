package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import io.github.egeozdemirr.corebank.gateway.infrastructure.routing.PathTemplates;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.http.HttpStatus;

/**
 * What the alarms watch (ADR-0018, ADR-0036): refused requests by path template, sends Kafka did not take, and refusals
 * that never reached the audit trail. Series an alarm needs exist at zero from the start: Prometheus cannot see an
 * increase in a series' first sample.
 */
final class RefusalMetrics {

    static final String REFUSED_METER = "corebank.gateway.refused.requests";
    static final String FAILED_SENDS_METER = "corebank.gateway.refusals.failed.sends";
    static final String LOST_METER = "corebank.gateway.refusals.lost";
    static final String PATH_TAG = "path";
    static final String STATUS_TAG = "status";
    static final String TOKEN_TAG = "token";
    static final String VALID_TOKEN = "valid";
    static final String NO_VALID_TOKEN = "none";

    private final MeterRegistry meters;
    private final Counter failedSends;
    private final Counter lost;

    RefusalMetrics(MeterRegistry meters) {
        this.meters = meters;
        this.failedSends = Counter.builder(FAILED_SENDS_METER)
                .description("Attempts to record refused requests that Kafka did not take; they are repeated")
                .register(meters);
        this.lost = Counter.builder(LOST_METER)
                .description("Refused requests that will never be in the audit trail")
                .register(meters);
        PathTemplates.all().forEach(template -> {
            refused(template, HttpStatus.UNAUTHORIZED.value(), NO_VALID_TOKEN);
            refused(template, HttpStatus.FORBIDDEN.value(), VALID_TOKEN);
        });
    }

    void refused(RefusedRequest request) {
        refused(request.pathTemplate(), request.status(),
                request.knownUser().isPresent() ? VALID_TOKEN : NO_VALID_TOKEN).increment();
    }

    void sendFailed() {
        failedSends.increment();
    }

    void lost(int refusals) {
        lost.increment(refusals);
    }

    private Counter refused(String pathTemplate, int status, String token) {
        return Counter.builder(REFUSED_METER)
                .description("Requests answered 401 or 403, by the gateway or a service behind it")
                .tag(PATH_TAG, pathTemplate)
                .tag(STATUS_TAG, Integer.toString(status))
                .tag(TOKEN_TAG, token)
                .register(meters);
    }
}
