package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.contracts.ContractSchemaValidator;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.ProtectedColumn;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;

/** Looks at transfers and reversals as events in the outbox by the time the answer is given (ADR-0037). */
class RecordedViewsIT extends ReversalApiIntegrationTest {

    private final ContractSchemaValidator contractValidator = new ContractSchemaValidator();

    @Test
    void whatAReviewerSees_isAnEventWithIdsAndTheReasonOnly() {
        String viewer = "checker-" + UUID.randomUUID();
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);

        assertThat(read(transferId, asChecker(viewer))).hasStatus(HttpStatus.OK);
        assertThat(readReversal(transferId, reversalId, asChecker(viewer))).hasStatus(HttpStatus.OK);

        List<JsonNode> views = viewsOf(viewer);
        assertThat(views).extracting(view -> payload(view).get("resource").asString())
                .containsExactlyInAnyOrder("TRANSFER", "REVERSAL");
        assertThat(views).allSatisfy(view -> {
            assertThat(payload(view).get("outcome").asString()).isEqualTo("SHOWN");
            assertThat(payload(view).get("reasonCode").asString()).isEqualTo("TRANSACTION_REVIEW");
            assertThat(payload(view).get("transferIds").get(0).asString()).isEqualTo(transferId);
            assertThat(view.toString()).doesNotContain(targetIban, "Mehmet Demir", "60000", "DUPLICATE_TRANSFER");
        });
        assertThat(decideReversal(transferId, reversalId, "rejection", REVERSAL_CHECKER)).hasStatus(HttpStatus.OK);
    }

    /** They are told that it does not exist; the refusal outlives the exception that says so. */
    @Test
    void whatIsAnsweredWithNotFound_isAnEventAllTheSame() {
        String somebodyElse = "maker-" + UUID.randomUUID();
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);

        assertThat(read(transferId, asMaker(somebodyElse))).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(readReversal(transferId, reversalId, asMaker(somebodyElse))).hasStatus(HttpStatus.NOT_FOUND);
        assertThat(read(UUID.randomUUID().toString(), asMaker(somebodyElse))).hasStatus(HttpStatus.NOT_FOUND);

        assertThat(viewsOf(somebodyElse)).hasSize(2).allSatisfy(view -> {
            assertThat(payload(view).get("outcome").asString()).isEqualTo("REFUSED");
            assertThat(payload(view).get("reasonCode").isNull()).isTrue();
            assertThat(payload(view).get("transferIds").get(0).asString()).isEqualTo(transferId);
        });
        assertThat(decideReversal(transferId, reversalId, "rejection", REVERSAL_CHECKER)).hasStatus(HttpStatus.OK);
    }

    /** The events are keyed by whoever looked, and each test looks as a user of its own. */
    private List<JsonNode> viewsOf(String viewer) {
        return jdbcClient.sql("""
                        SELECT id, payload_ciphertext FROM outbox_event
                         WHERE event_type = 'TransferViewed' AND partition_key = :viewer
                        """)
                .param("viewer", viewer)
                .query((row, number) -> cipher.decrypt(row.getBytes("payload_ciphertext"),
                        ProtectedColumn.OUTBOX_EVENT_PAYLOAD, row.getObject("id", UUID.class))).list().stream()
                .peek(message -> assertThat(contractValidator.validate(EventCatalog.TRANSFER_VIEWED_V1, message))
                        .isEmpty())
                .map(jsonMapper::readTree).toList();
    }

    private static JsonNode payload(JsonNode event) {
        return event.get("payload");
    }
}
