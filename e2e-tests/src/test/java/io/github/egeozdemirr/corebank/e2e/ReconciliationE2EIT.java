package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The nightly reconciliation (ADR-0023), run every ten seconds here, checks the ledger after a real transfer and finds
 * it balanced; auditors read its runs through the gateway, and nobody else does.
 */
class ReconciliationE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    private static final int OK = 200;
    private static final int CREATED = 201;
    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final int NOT_FOUND = 404;
    private static final String SYSTEM_RECONCILIATION = "system:reconciliation";

    private final CorebankClient client = new CorebankClient(CorebankEnvironment.get());

    @Test
    void aRunAfterAPostedTransfer_findsTheLedgerBalanced() {
        Instant postedAt = postATransfer();

        JsonNode run = awaitRunStartedAfter(postedAt);

        assertThat(run.path("actor").asString()).isEqualTo(SYSTEM_RECONCILIATION);
        assertThat(run.path("balanced").asBoolean()).isTrue();
        assertThat(run.path("accountsChecked").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(run.path("postingsChecked").asLong()).isPositive();
        JsonNode counts = run.path("imbalanceCounts");
        assertThat(counts.path("accountBalances").asInt() + counts.path("currencyTotals").asInt()
                + counts.path("postingTotals").asInt()).isZero();

        Response details = client.reconciliationRun(run.path("runId").asString());
        assertThat(details.status()).isEqualTo(OK);
        assertThat(details.text("runId")).isEqualTo(run.path("runId").asString());
        assertThat(details.body().path("imbalances").isEmpty()).isTrue();
    }

    @Test
    void anUnknownRun_isNotFound() {
        assertThat(client.reconciliationRun(UUID.randomUUID().toString()).status()).isEqualTo(NOT_FOUND);
    }

    @Test
    void onlyAuditorsReadTheRuns() {
        assertThat(client.reconciliationRunsAsAccountAdministrator().status()).isEqualTo(FORBIDDEN);
        assertThat(client.reconciliationRunsWithoutToken().status()).isEqualTo(UNAUTHORIZED);
    }

    private Instant postATransfer() {
        Response source = openAccount("Ferhat Sentetik Mutabakat", "500.00");
        Response target = openAccount("Gamze Sentetik Mutabakat", null);
        Response transfer = client.createTransfer(source.text("accountId"), target.text("iban"),
                "Gamze Sentetik Mutabakat", "120.00");
        assertThat(transfer.status()).as(transfer.body().toString()).isEqualTo(CREATED);
        assertThat(transfer.text("status")).isEqualTo("POSTED");
        return Instant.parse(transfer.text("postedAt"));
    }

    private Response openAccount(String holderName, String openingDeposit) {
        Response account = client.openAccount(holderName, SyntheticTckn.next(), openingDeposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        return account;
    }

    /** The newest run comes first; any run that started after the posting has read it. */
    private JsonNode awaitRunStartedAfter(Instant postedAt) {
        AtomicReference<JsonNode> found = new AtomicReference<>();
        await().atMost(EVENTUAL).untilAsserted(() -> {
            Response runs = client.reconciliationRuns();
            assertThat(runs.status()).isEqualTo(OK);
            JsonNode newest = StreamSupport.stream(runs.body().path("runs").spliterator(), false)
                    .filter(run -> Instant.parse(run.path("startedAt").asString()).isAfter(postedAt))
                    .findFirst()
                    .orElse(null);
            assertThat(newest).as("a run started after the posting").isNotNull();
            found.set(newest);
        });
        return found.get();
    }
}
