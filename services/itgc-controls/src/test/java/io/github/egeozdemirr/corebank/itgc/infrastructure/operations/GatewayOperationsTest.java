package io.github.egeozdemirr.corebank.itgc.infrastructure.operations;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditChainCheck;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck.Deviation;
import io.github.egeozdemirr.corebank.itgc.domain.operations.AuditIndexCheck;
import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationRun;
import io.github.egeozdemirr.corebank.itgc.infrastructure.source.SourceReader;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GatewayOperationsTest {

    private static final String GATEWAY = "http://gateway.test";
    private static final String INDEX = "/audit/subjects/verify";
    private static final int PAGE_SIZE = 2;
    private static final UUID FIRST = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID SECOND = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID THIRD = UUID.fromString("00000000-0000-0000-0000-000000000003");

    private final RestClient.Builder builder = RestClient.builder().baseUrl(GATEWAY);
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final GatewayReader gateway = new GatewayReader(new SourceReader(builder, () -> "the-token"));
    private final GatewayReconciliationRuns runs = new GatewayReconciliationRuns(gateway, properties(PAGE_SIZE));
    private final GatewayAuditChain chain = new GatewayAuditChain(gateway);
    private final GatewayAuditSubjectIndex index = new GatewayAuditSubjectIndex(gateway);

    /** A run that finished between two requests moves the others back, so one of them is seen twice. */
    @Test
    void readsEveryPage_andCountsARepeatedRunOnce() {
        page(0, 3, run(THIRD, true), run(SECOND, false));
        page(1, 4, run(SECOND, false), run(FIRST, true));
        page(2, 4);

        assertThat(runs.all()).extracting(ReconciliationRun::id).containsExactly(THIRD, SECOND, FIRST);
        server.verify();
    }

    @Test
    void readsWhatTheRunFound() {
        page(0, 1, run(FIRST, false));
        page(1, 1);

        assertThat(runs.all()).containsExactly(
                new ReconciliationRun(FIRST, Instant.parse("2026-12-20T02:00:04Z"), false, 5, 9));
    }

    @Test
    void fewerRunsThanAnnounced_areNoPopulation() {
        page(0, 2, run(FIRST, true));
        page(1, 2);

        assertUnavailable(runs::all, UnavailableReason.UNEXPECTED_ANSWER);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"runs\": []}", "{\"runs\": [{}], \"totalRuns\": 1}",
            "{\"runs\": [{\"runId\": \"00000000-0000-0000-0000-000000000001\","
                    + " \"finishedAt\": \"2026-12-20T02:00:04Z\"}], \"totalRuns\": 1}"})
    void anAnswerWithoutWhatTheTestNeeds_isNoVerdict(String json) {
        answer("/ops/reconciliation-runs?page=0&size=2", json);

        assertUnavailable(runs::all, UnavailableReason.UNEXPECTED_ANSWER);
    }

    @Test
    void readsAChainThatHolds() {
        answer("/audit/verify", "{\"status\": \"VALID\", \"verifiedRecords\": 12}");

        assertThat(chain.verify()).isEqualTo(new AuditChainCheck(12, Optional.empty()));
    }

    @Test
    void readsWhereAChainBreaks() {
        answer("/audit/verify", """
                {"status": "BROKEN", "verifiedRecords": 6, "firstBrokenSequenceNumber": 7,
                 "breakReason": "SEQUENCE_GAP"}""");

        assertThat(chain.verify())
                .isEqualTo(new AuditChainCheck(6, Optional.of(new AuditChainCheck.Break(7, "SEQUENCE_GAP"))));
    }

    /** Only the two documented answers count; anything else is never taken for a chain that holds. */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\": \"VALID\"}", "{\"status\": \"UNKNOWN\", \"verifiedRecords\": 12}",
            "{\"status\": \"BROKEN\", \"verifiedRecords\": 6}"})
    void anUnknownAnswerAboutTheChain_isNoVerdict(String json) {
        answer("/audit/verify", json);

        assertUnavailable(chain::verify, UnavailableReason.UNEXPECTED_ANSWER);
    }

    @Test
    void readsHowTheIndexDiffers_andWhatWasErased() {
        answer(INDEX, """
                {"status": "DIFFERS", "generation": 2, "checkedRecords": 40,
                 "missing": {"count": 3, "firstSequenceNumber": 7},
                 "unfounded": {"count": 0, "firstSequenceNumber": null},
                 "unreadable": {"count": 1, "firstSequenceNumber": 9},
                 "erased": [{"keyId": 1, "records": 10}]}""");

        assertThat(index.verify()).isEqualTo(new AuditIndexCheck(40, new Deviation(3, 7), Deviation.NONE,
                new Deviation(1, 9), Map.of(1, 10L)));
    }

    @Test
    void anIndexThatIsNotBuiltYet_isNoVerdict() {
        answer(INDEX, "{\"status\": \"NOT_BUILT\"}");

        assertUnavailable(index::verify, UnavailableReason.NOT_RECORDED);
    }

    /** Also an answer that calls itself a match and counts differences. */
    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"status\": \"MATCHES\"}",
            "{\"status\": \"MATCHES\", \"checkedRecords\": 4, \"missing\": {\"count\": 1, \"firstSequenceNumber\": 2},"
                    + " \"unfounded\": {\"count\": 0}, \"unreadable\": {\"count\": 0}, \"erased\": []}",
            "{\"status\": \"DIFFERS\", \"checkedRecords\": 4, \"missing\": {\"count\": 1},"
                    + " \"unfounded\": {\"count\": 0}, \"unreadable\": {\"count\": 0}, \"erased\": []}",
            "{\"status\": \"MATCHES\", \"checkedRecords\": 4, \"missing\": {\"count\": 0},"
                    + " \"unfounded\": {\"count\": 0}, \"unreadable\": {\"count\": 0}}"})
    void anUnknownAnswerAboutTheIndex_isNoVerdict(String json) {
        answer(INDEX, json);

        assertUnavailable(index::verify, UnavailableReason.UNEXPECTED_ANSWER);
    }

    @Test
    void aRefusal_andAPathThatIsNotThere_areNoVerdict() {
        server.expect(requestTo(GATEWAY + "/audit/verify")).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertUnavailable(chain::verify, UnavailableReason.ACCESS_REFUSED);

        server.reset();
        server.expect(requestTo(GATEWAY + "/audit/verify")).andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertUnavailable(chain::verify, UnavailableReason.UNEXPECTED_ANSWER);
    }

    @Test
    void aPageHoldsAtLeastOneRun() {
        assertThatThrownBy(() -> properties(0)).isInstanceOf(IllegalArgumentException.class);
    }

    private static OperationsProperties properties(int pageSize) {
        return new OperationsProperties(URI.create(GATEWAY), "corebank-gateway", Duration.ofSeconds(1), pageSize,
                Duration.ofHours(26));
    }

    private void page(int number, long total, String... found) {
        answer("/ops/reconciliation-runs?page=" + number + "&size=" + PAGE_SIZE,
                "{\"runs\": [" + String.join(",", found) + "], \"totalRuns\": " + total + "}");
    }

    private static String run(UUID id, boolean balanced) {
        return """
                {"runId": "%s", "startedAt": "2026-12-20T02:00:00Z", "finishedAt": "2026-12-20T02:00:04Z",
                 "actor": "system:reconciliation", "accountsChecked": 5, "postingsChecked": 9, "balanced": %s}"""
                .formatted(id, balanced);
    }

    private void answer(String path, String json) {
        server.expect(requestTo(GATEWAY + path)).andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer the-token"))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));
    }

    private static void assertUnavailable(ThrowingCallable read, UnavailableReason reason) {
        assertThatThrownBy(read).isInstanceOfSatisfying(SourceUnavailableException.class,
                unavailable -> assertThat(unavailable.reason()).isEqualTo(reason));
    }
}
