package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.OutboxMessages;
import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/** Helpers for the reversal endpoints (ADR-0016) on top of the transfer API test base. */
abstract class ReversalApiIntegrationTest extends TransferApiIntegrationTest {

    static final String REVERSER = "reverser-1";
    /** A checker other than the transfer's own ({@link #CHECKER}), who may therefore decide its reversal. */
    static final String REVERSAL_CHECKER = "checker-2";
    static final String REVERSALS = TRANSFERS + "/{transferId}/reversals";
    static final String CORRELATION_HEADER = "X-Correlation-Id";
    static final String REQUEST_BODY = """
            {"reasonCode": "%s"}
            """;

    /** A transfer above the approval threshold, approved by {@link #CHECKER} and posted. */
    String postedTransfer() {
        String transferId = transferIdOf(create("60000.00"));
        assertThat(approve(transferId, CHECKER)).hasStatus(HttpStatus.OK);
        return transferId;
    }

    MvcTestResult requestReversal(String transferId) {
        return requestReversal(transferId, UUID.randomUUID().toString(), "trace-" + UUID.randomUUID());
    }

    MvcTestResult requestReversal(String transferId, String idempotencyKey, String correlationId) {
        return mvc.post().uri(REVERSALS, transferId)
                .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(TestTokens.reverser(REVERSER)))
                .header(RETIRED_ACTOR_HEADER, SPOOFED_ACTOR).header(IDEMPOTENCY_KEY_HEADER, idempotencyKey)
                .header(CORRELATION_HEADER, correlationId)
                .contentType(MediaType.APPLICATION_JSON).content(REQUEST_BODY.formatted("DUPLICATE_TRANSFER"))
                .exchange();
    }

    /** A posted transfer with a pending reversal; returns the reversal id. */
    String pendingReversalOf(String transferId) {
        MvcTestResult requested = requestReversal(transferId);
        assertThat(requested).hasStatus(HttpStatus.CREATED);
        return reversalIdOf(requested);
    }

    MvcTestResult decideReversal(String transferId, String reversalId, String decision, String actor) {
        return mvc.post().uri(REVERSALS + "/{reversalId}/" + decision, transferId, reversalId)
                .header(HttpHeaders.AUTHORIZATION, asChecker(actor)).header(RETIRED_ACTOR_HEADER, SPOOFED_ACTOR)
                .header(IDEMPOTENCY_KEY_HEADER, UUID.randomUUID().toString()).exchange();
    }

    MvcTestResult readReversal(String transferId, String reversalId, String authorization) {
        return mvc.get().uri(REVERSALS + "/{reversalId}", transferId, reversalId)
                .param("reason", "TRANSACTION_REVIEW")
                .header(HttpHeaders.AUTHORIZATION, authorization).exchange();
    }

    String reversalIdOf(MvcTestResult result) {
        return json(result).get("reversalId").asString();
    }

    String storedReversalStatus(String reversalId) {
        return jdbcClient.sql("SELECT status FROM transfer_reversal WHERE id = :id")
                .param("id", UUID.fromString(reversalId)).query(String.class).single();
    }

    long reversalRequestsFor(String reversalId) {
        return accountService.reversalRequests().stream()
                .filter(request -> request.getReversalPostingId().equals(reversalId)).count();
    }

    List<String> reversalReviewReasonsOf(String reversalId) {
        return jdbcClient.sql("SELECT reason FROM reversal_review WHERE reversal_id = :id")
                .param("id", UUID.fromString(reversalId)).query(String.class).list();
    }

    /** The reversal's outbox rows in publishing order, with the decrypted message under {@code payload}. */
    List<Map<String, Object>> reversalOutboxRowsOf(String reversalId) {
        return new OutboxMessages(jdbcClient, cipher).rowsOf(UUID.fromString(reversalId));
    }

    JsonNode reversalEventOf(String reversalId, String eventType) {
        return jsonMapper.readTree(new OutboxMessages(jdbcClient, cipher).single(UUID.fromString(reversalId),
                eventType));
    }
}
