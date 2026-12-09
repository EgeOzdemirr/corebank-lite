package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The trace of a request continues into the events it writes (ADR-0019): the outbox keeps the request's traceparent,
 * which the relay sends as a Kafka header (libs/outbox: KafkaOrderedSenderTest, OutboxRelayIT). Its log lines are JSON
 * with the request's correlation id, and without the actor the logging context holds for the events.
 */
class TracingIT extends TransferApiIntegrationTest {

    private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
    private static final String CALLER_SPAN_ID = "00f067aa0ba902b7";
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-" + CALLER_SPAN_ID + "-01";

    @Test
    void eventsOfATracedRequest_carryItsTraceInTheOutbox() {
        MvcTestResult created = mvc.post().uri(TRANSFERS).header(HttpHeaders.AUTHORIZATION, asMaker(MAKER))
                .header(IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString()).header("traceparent", TRACEPARENT)
                .contentType(MediaType.APPLICATION_JSON).content(createBody("100.00")).exchange();
        assertThat(created).hasStatus(HttpStatus.CREATED);

        List<String> traceParents = jdbcClient.sql("SELECT trace_parent FROM outbox_event WHERE aggregate_id = :id")
                .param("id", UUID.fromString(transferIdOf(created))).query(String.class).list();

        // Requested, approved and posted: all in the caller's trace, under this service's own span, sampled as asked.
        assertThat(traceParents).hasSize(3).allSatisfy(traceParent -> assertThat(traceParent)
                .matches("00-" + TRACE_ID + "-[0-9a-f]{16}-01")
                .doesNotContain(CALLER_SPAN_ID));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void logLinesOfAnAuthenticatedRequest_leaveTheActorOut(CapturedOutput output) {
        MvcTestResult unknown = mvc.get().uri(TRANSFERS + "/" + UUID.randomUUID())
                .header(HttpHeaders.AUTHORIZATION, asMaker(MAKER)).exchange();

        assertThat(unknown).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(output.getOut()).contains("Request rejected: TRANSFER_NOT_FOUND").contains("\"correlationId\"")
                .doesNotContain("\"actorUserId\"").doesNotContain(MAKER);
    }
}
