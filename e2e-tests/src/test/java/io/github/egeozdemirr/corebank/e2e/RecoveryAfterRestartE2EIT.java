package io.github.egeozdemirr.corebank.e2e;

import static io.github.egeozdemirr.corebank.e2e.support.AuditRecords.occurredAt;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.BusinessDay;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * The guide's definition of done for week 3: a transfer whose posting outcome is unknown is completed after
 * transfer-service crashes and comes back, and the money moves exactly once (ADR-0005).
 */
class RecoveryAfterRestartE2EIT {

    private static final Duration RECOVERY = Duration.ofSeconds(120);
    private static final Duration EVENTUAL = Duration.ofSeconds(60);

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final Databases databases = environment.databases();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void unknownPostingOutcome_isRecoveredAfterTransferServiceRestarts() {
        Response source = client.openAccount("Mert Sentetik Kurtarma", SyntheticTckn.next(), "100000.00");
        Response target = client.openAccount("Selin Sentetik Kurtarma", SyntheticTckn.next(), null);
        BusinessDay.of(environment).awaitRoomForOneTest();
        // Above the approval threshold (50 000 TRY), so the posting happens on approval, after recording.
        Response requested = client.createTransfer(source.text("accountId"), target.text("iban"),
                "Selin Sentetik Kurtarma", "60000.00");
        assertThat(requested.status()).isEqualTo(202);
        assertThat(requested.text("status")).isEqualTo("PENDING_APPROVAL");
        String transferId = requested.text("transferId");

        environment.pause(CorebankEnvironment.ACCOUNT_SERVICE);
        Response approved;
        try {
            approved = client.approveTransfer(transferId);
            environment.kill(CorebankEnvironment.TRANSFER_SERVICE);
        } finally {
            environment.resume(CorebankEnvironment.ACCOUNT_SERVICE);
        }
        // Not known whether account-service posted it: the transfer stays APPROVED and is not failed (ADR-0005).
        assertThat(approved.status()).isEqualTo(202);
        assertThat(approved.text("status")).isEqualTo("APPROVED");

        environment.start(CorebankEnvironment.TRANSFER_SERVICE);

        await().atMost(RECOVERY).untilAsserted(() -> assertThat(client.transfer(transferId).text("status"))
                .isEqualTo("POSTED"));
        assertThat(balanceOf(source)).isEqualTo("40000.00");
        assertThat(balanceOf(target)).isEqualTo("60000.00");
        // The recovery job posts with the correlation id of the request that created the transfer (ADR-0008).
        await().atMost(EVENTUAL).untilAsserted(() -> {
            List<Map<String, Object>> records = databases.auditRecordsOfCorrelations(requested.correlationId(),
                    approved.correlationId());
            assertThat(records).extracting(row -> row.get("event_type"))
                    .containsExactlyInAnyOrder("TransferRequested", "TransferApproved", "TransferPosted");
            assertThat(occurredAt(records, "TransferRequested")).isBefore(occurredAt(records, "TransferApproved"));
            assertThat(occurredAt(records, "TransferApproved")).isBefore(occurredAt(records, "TransferPosted"));
        });
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.notificationsOfTransfer(transferId))
                .hasSize(3));
    }

    private String balanceOf(Response account) {
        return client.balance(account.text("accountId")).body().path("balance").path("amount").asString();
    }
}
