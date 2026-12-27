package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.TestTokens;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import tools.jackson.databind.JsonNode;

/**
 * The transfer list and the reversal queue against PostgreSQL: the optional filters of the queries, newest first, and
 * who sees what. The database is shared, so the tests that read the first page run days after every other test's
 * transfers, each on a day of its own, and a customer's list is read for a maker no other test uses.
 */
class ListingIT extends ReversalApiIntegrationTest {

    private static final String REVERSAL_QUEUE = "/api/v1/reversals";
    private static final String APPROVAL_AMOUNT = "60000.00";
    private static final String SMALL_AMOUNT = "100.00";
    private static final Duration LATER_THAN_OTHER_TESTS = Duration.ofDays(1);
    private static final Duration PENDING_TRANSFERS_DAY = Duration.ofDays(2);
    private static final Duration PENDING_REVERSALS_DAY = Duration.ofDays(3);

    @BeforeEach
    void runAfterTheOtherTestsTransfers() {
        clock.setInstant(TestTransfers.NOW.plus(LATER_THAN_OTHER_TESTS));
    }

    @Test
    void checkerListsPendingTransfersNewestFirst() {
        clock.setInstant(TestTransfers.NOW.plus(PENDING_TRANSFERS_DAY));
        String older = transferIdOf(create(APPROVAL_AMOUNT));
        clock.setInstant(TestTransfers.NOW.plus(PENDING_TRANSFERS_DAY).plusSeconds(1));
        String newer = transferIdOf(create(APPROVAL_AMOUNT));

        MvcTestResult listed = list(TRANSFERS + "?status=PENDING_APPROVAL&size=2", asChecker(CHECKER));

        assertThat(listed).hasStatus(HttpStatus.OK);
        JsonNode page = json(listed);
        assertThat(idsOf(page.get("transfers"), "transferId")).containsExactly(newer, older);
        assertThat(statusesOf(page.get("transfers"))).containsOnly("PENDING_APPROVAL");
        assertThat(page.get("totalTransfers").asLong()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void customerSeesOnlyTheirOwnTransfersPageByPage() {
        String maker = "lister-" + UUID.randomUUID();
        String first = transferIdOf(create(maker, createBody(SMALL_AMOUNT)));
        String second = transferIdOf(create(maker, createBody(APPROVAL_AMOUNT)));
        create(APPROVAL_AMOUNT);

        JsonNode firstPage = json(list(TRANSFERS + "?size=1", asMaker(maker)));
        JsonNode secondPage = json(list(TRANSFERS + "?size=1&page=1", asMaker(maker)));
        JsonNode posted = json(list(TRANSFERS + "?status=POSTED", asMaker(maker)));

        assertThat(firstPage.get("totalTransfers").asLong()).isEqualTo(2);
        assertThat(idsOf(firstPage.get("transfers"), "transferId")).hasSize(1);
        assertThat(List.of(idsOf(firstPage.get("transfers"), "transferId").getFirst(),
                idsOf(secondPage.get("transfers"), "transferId").getFirst())).containsExactlyInAnyOrder(first, second);
        assertThat(idsOf(posted.get("transfers"), "transferId")).containsExactly(first);
    }

    @Test
    void checkerListsPendingReversals() {
        clock.setInstant(TestTransfers.NOW.plus(PENDING_REVERSALS_DAY));
        String transferId = postedTransfer();
        String reversalId = pendingReversalOf(transferId);

        MvcTestResult listed = list(REVERSAL_QUEUE + "?status=PENDING_APPROVAL&size=1", asChecker(REVERSAL_CHECKER));

        assertThat(listed).hasStatus(HttpStatus.OK);
        JsonNode page = json(listed);
        assertThat(idsOf(page.get("reversals"), "reversalId")).containsExactly(reversalId);
        assertThat(page.get("reversals").get(0).get("transferId").asString()).isEqualTo(transferId);
        assertThat(page.get("totalReversals").asLong()).isPositive();
        leaveNoReversalWaiting(transferId, reversalId);
    }

    @Test
    void reverserListsRejectedReversalsOnly() {
        String pendingTransfer = postedTransfer();
        String pending = pendingReversalOf(pendingTransfer);
        String rejectedTransfer = postedTransfer();
        String rejected = pendingReversalOf(rejectedTransfer);
        assertThat(decideReversal(rejectedTransfer, rejected, "rejection", REVERSAL_CHECKER)).hasStatus(HttpStatus.OK);

        JsonNode page = json(list(REVERSAL_QUEUE + "?status=REJECTED&size=100",
                TestTokens.bearer(TestTokens.reverser(REVERSER))));

        assertThat(idsOf(page.get("reversals"), "reversalId")).contains(rejected).doesNotContain(pending);
        assertThat(statusesOf(page.get("reversals"))).containsOnly("REJECTED");
        leaveNoReversalWaiting(pendingTransfer, pending);
    }

    @Test
    void customerCannotReadTheReversalQueue() {
        assertThat(list(REVERSAL_QUEUE, asMaker(MAKER))).hasStatus(HttpStatus.FORBIDDEN);
    }

    /** The reversal metrics tests expect no reversal left waiting for a checker by other test classes. */
    private void leaveNoReversalWaiting(String transferId, String reversalId) {
        assertThat(decideReversal(transferId, reversalId, "rejection", REVERSAL_CHECKER)).hasStatus(HttpStatus.OK);
    }

    private MvcTestResult list(String uri, String authorization) {
        return mvc.get().uri(uri).param("reason", "TRANSACTION_REVIEW")
                .header(HttpHeaders.AUTHORIZATION, authorization).exchange();
    }

    private static List<String> idsOf(JsonNode items, String idField) {
        List<String> ids = new ArrayList<>();
        items.forEach(item -> ids.add(item.get(idField).asString()));
        return ids;
    }

    private static List<String> statusesOf(JsonNode items) {
        List<String> statuses = new ArrayList<>();
        items.forEach(item -> statuses.add(item.get("status").asString()));
        return statuses;
    }
}
