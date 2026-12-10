package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One transfer is one trace in Jaeger (ADR-0019). The trace starts at the caller's {@code traceparent} and runs
 * through the gateway, transfer-service, its gRPC posting call into account-service, and the consumers in
 * audit-service and notification-service, which continue it from the trace context the outbox stored with each event.
 * No span carries the transfer's personal data.
 */
class TraceE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(1);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    /**
     * A query that times out is asked again within {@link #EVENTUAL}, but only this many times in a row: one slow
     * answer of a busy Jaeger is no failure, a Jaeger that keeps not answering is.
     */
    private static final int MAX_CONSECUTIVE_QUERY_TIMEOUTS = 3;
    private static final int OK = 200;
    private static final int CREATED = 201;
    private static final int TRACE_ID_BYTES = 16;
    private static final int SPAN_ID_BYTES = 8;
    /** Version 00 of the W3C trace context, sampled. */
    private static final String TRACE_PARENT_FORMAT = "00-%s-%s-01";
    private static final String POSTING_CALL = "corebank.ledger.v1.LedgerService/PostTransfer";
    private static final List<String> SERVICES = List.of(CorebankEnvironment.GATEWAY,
            CorebankEnvironment.TRANSFER_SERVICE, CorebankEnvironment.ACCOUNT_SERVICE,
            CorebankEnvironment.AUDIT_SERVICE, CorebankEnvironment.NOTIFICATION_SERVICE);
    /** Any Turkish IBAN, whether or not this class sent it. */
    private static final Pattern IBAN = Pattern.compile("TR\\d{24}");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final PersonalData personalData = new PersonalData();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(REQUEST_TIMEOUT).build();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private int consecutiveQueryTimeouts;

    @Test
    void aTransferIsOneTraceThroughEveryServiceIncludingTheGrpcPostingCall() {
        Response source = openAccount("Ferhat Sentetik Iz", "900.00");
        Response target = openAccount("Gamze Sentetik Iz", null);
        String traceId = HexFormat.of().formatHex(randomBytes(TRACE_ID_BYTES));
        String parentSpanId = HexFormat.of().formatHex(randomBytes(SPAN_ID_BYTES));
        String traceParent = TRACE_PARENT_FORMAT.formatted(traceId, parentSpanId);

        Response transfer = client.createTransferInTrace(source.text("accountId"), target.text("iban"),
                personalData.remember("Gamze Sentetik Iz"), "300.00", traceParent);

        assertThat(transfer.status()).as(transfer.body().toString()).isEqualTo(CREATED);
        assertThat(transfer.text("status")).isEqualTo("POSTED");
        JsonNode trace = awaitCompleteTrace(traceId);

        String spans = trace.toString();
        assertThat(spans).doesNotContainPattern(IBAN);
        personalData.values().forEach(value -> assertThat(spans).doesNotContain(value));
    }

    private Response openAccount(String holderName, String openingDeposit) {
        Response account = client.openAccount(personalData.remember(holderName),
                personalData.remember(SyntheticTckn.next()), openingDeposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        personalData.remember(account.text("iban"));
        return account;
    }

    /**
     * Each service exports its spans in batches, and a span only when it ends: Jaeger can already show a service's
     * early spans (its security filters) while the spans that end later (the gRPC call) are still on their way. So
     * the trace counts as complete only when every service and both ends of the gRPC call are in it.
     */
    private JsonNode awaitCompleteTrace(String traceId) {
        AtomicReference<JsonNode> complete = new AtomicReference<>();
        await().atMost(EVENTUAL).pollInterval(POLL_INTERVAL).untilAsserted(() -> {
            JsonNode trace = trace(traceId).orElseThrow(() -> new AssertionError("Jaeger has no span of the trace"));
            assertThat(servicesOf(trace)).as("the services in the trace").containsAll(SERVICES);
            assertThat(operationsOf(trace, CorebankEnvironment.TRANSFER_SERVICE)).as("the gRPC client span")
                    .contains(POSTING_CALL);
            assertThat(operationsOf(trace, CorebankEnvironment.ACCOUNT_SERVICE)).as("the gRPC server span")
                    .contains(POSTING_CALL);
            complete.set(trace);
        });
        return complete.get();
    }

    /**
     * The trace as Jaeger's query API has it so far, or empty while Jaeger has no span of it. A timed-out query is an
     * {@link AssertionError}, which the caller's wait asks again, until {@link #MAX_CONSECUTIVE_QUERY_TIMEOUTS} in a
     * row; any other failure ends the test at once.
     */
    private Optional<JsonNode> trace(String traceId) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(environment.jaegerUrl() + "/api/traces/" + traceId))
                .timeout(REQUEST_TIMEOUT).GET().build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            consecutiveQueryTimeouts = 0;
            if (response.statusCode() != OK) {
                return Optional.empty();
            }
            JsonNode traces = jsonMapper.readTree(response.body()).path("data");
            return traces.isEmpty() ? Optional.empty() : Optional.of(traces.get(0));
        } catch (HttpTimeoutException timeout) {
            consecutiveQueryTimeouts++;
            String message = "Jaeger's query timed out after %d s (%d in a row)"
                    .formatted(REQUEST_TIMEOUT.toSeconds(), consecutiveQueryTimeouts);
            if (consecutiveQueryTimeouts >= MAX_CONSECUTIVE_QUERY_TIMEOUTS) {
                throw new IllegalStateException(message, timeout);
            }
            throw new AssertionError(message, timeout);
        } catch (IOException exception) {
            throw new IllegalStateException("Jaeger's query API failed", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while reading the trace", exception);
        }
    }

    private Set<String> servicesOf(JsonNode trace) {
        return StreamSupport.stream(trace.path("processes").spliterator(), false)
                .map(process -> process.path("serviceName").asString())
                .collect(Collectors.toSet());
    }

    private Set<String> operationsOf(JsonNode trace, String service) {
        return StreamSupport.stream(trace.path("spans").spliterator(), false)
                .filter(span -> service.equals(
                        trace.path("processes").path(span.path("processID").asString()).path("serviceName").asString()))
                .map(span -> span.path("operationName").asString())
                .collect(Collectors.toSet());
    }

    private static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }
}
