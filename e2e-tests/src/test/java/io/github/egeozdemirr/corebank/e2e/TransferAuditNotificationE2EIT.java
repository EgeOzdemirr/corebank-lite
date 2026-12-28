package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import tools.jackson.databind.JsonNode;

/**
 * A transfer through the whole system: two accounts opened in account-service, the transfer made in transfer-service
 * and posted over gRPC, every event published by the outbox relays, chained by audit-service and turned into
 * notifications by notification-service.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TransferAuditNotificationE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    private static final int LAST = Integer.MAX_VALUE;

    /** Every name, TCKN and IBAN this class sends. */
    private static final PersonalData PERSONAL_DATA = new PersonalData();

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final Databases databases = environment.databases();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    @Order(1)
    void postedTransfer_isAuditedInOneValidChainAndNotifiesBothHolders() {
        Response source = openAccount("Ece Sentetik Gönderen", "5000.00");
        Response target = openAccount("Baran Sentetik Alıcı", null);
        String beneficiary = remember("Baran Sentetik Alıcı");

        Response transfer = client.createTransfer(source.text("accountId"), target.text("iban"),
                beneficiary, "1500.00");

        assertThat(transfer.status()).isEqualTo(201);
        assertThat(transfer.text("status")).isEqualTo("POSTED");
        String transferId = transfer.text("transferId");
        assertThat(balanceOf(source)).isEqualTo("3500.00");
        assertThat(balanceOf(target)).isEqualTo("1500.00");

        await().atMost(EVENTUAL).untilAsserted(() -> {
            assertThat(eventTypesOf(source)).containsExactly("AccountOpened");
            assertThat(eventTypesOf(target)).containsExactly("AccountOpened");
            assertThat(eventTypesOf(transfer))
                    .containsExactly("TransferRequested", "TransferApproved", "TransferPosted");
        });
        assertStoredEncrypted(source);
        assertStoredEncrypted(transfer);
        assertChainValid();

        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.notificationsOfTransfer(transferId))
                .extracting(row -> row.get("template") + "/" + row.get("channel") + "/"
                        + row.get("recipient_account_id"))
                .containsExactlyInAnyOrder(
                        "TRANSFER_SENT/EMAIL/" + source.text("accountId"),
                        "TRANSFER_SENT/SMS/" + source.text("accountId"),
                        "TRANSFER_RECEIVED/EMAIL/" + target.text("accountId")));
    }

    @Test
    @Order(2)
    void transferWithoutFunds_failsAndOnlyTheSenderIsNotified() {
        Response source = openAccount("Ada Sentetik Yetersiz", "100.00");
        Response target = openAccount("Can Sentetik Hedef", null);

        Response transfer = client.createTransfer(source.text("accountId"), target.text("iban"),
                remember("Can Sentetik Hedef"), "500.00");

        assertThat(transfer.status()).isEqualTo(201);
        assertThat(transfer.text("status")).isEqualTo("FAILED");
        assertThat(transfer.text("failureCode")).isEqualTo("INSUFFICIENT_FUNDS");
        String transferId = transfer.text("transferId");
        assertThat(balanceOf(source)).isEqualTo("100.00");

        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(eventTypesOf(transfer))
                .containsExactly("TransferRequested", "TransferApproved", "TransferFailed"));
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.notificationsOfTransfer(transferId))
                .extracting(row -> row.get("template") + "/" + row.get("recipient_account_id"))
                .containsExactly("TRANSFER_FAILED/" + source.text("accountId")));
    }

    /** A record changed behind the application's back is reported, and the chain is sound again once restored. */
    @Test
    @Order(3)
    void changedAuditRecord_breaksTheChainAtThatRecord() {
        Response source = openAccount("Ela Sentetik Denetim", "900.00");
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.auditRecordsOfCorrelations(
                source.correlationId())).isNotEmpty());
        long sequenceNumber = (Long) databases.auditRecordsOfCorrelations(source.correlationId()).getFirst()
                .get("sequence_number");

        databases.flipAuditCiphertextBit(sequenceNumber);
        try {
            Response verification = client.verifyAuditTrail();
            assertThat(verification.status()).isEqualTo(200);
            assertThat(verification.text("status")).isEqualTo("BROKEN");
            assertThat(verification.body().path("firstBrokenSequenceNumber").asLong()).isEqualTo(sequenceNumber);
            assertThat(verification.text("breakReason")).isEqualTo("RECORD_HASH_MISMATCH");
        } finally {
            databases.flipAuditCiphertextBit(sequenceNumber);
        }
        assertChainValid();
    }

    /**
     * The audit viewer's list through the gateway (ADR-0021): the transfer's records newest first, every message
     * readable and masked, so no name, TCKN or full IBAN of this run reaches the viewer; the read is a record itself.
     */
    @Test
    @Order(4)
    void auditRecords_areListedWithMaskedMessagesForAuditorsOnly() {
        Response source = openAccount("Nil Sentetik Görüntü", "800.00");
        Response target = openAccount("Ozan Sentetik Görüntü", null);
        Response transfer = client.createTransfer(source.text("accountId"), target.text("iban"),
                remember("Ozan Sentetik Görüntü"), "200.00");
        assertThat(transfer.text("status")).as(transfer.body().toString()).isEqualTo("POSTED");
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(eventTypesOf(transfer)).hasSize(3));

        Response records = client.auditRecordsOf(transfer.correlationId());
        Response refused = client.auditRecordsAsAccountAdministrator(transfer.correlationId());

        assertThat(records.status()).as(records.body().toString()).isEqualTo(200);
        // Record-level fields only: each message repeats eventType inside it.
        // Newest first in the chain, which keeps the order of arrival: the three topics may arrive in any order.
        assertThat(records.body().get("records").valueStream().map(record -> record.get("eventType").asString()))
                .containsExactlyInAnyOrder("TransferPosted", "TransferApproved", "TransferRequested");
        assertThat(records.body().get("records").valueStream().map(record -> record.get("sequenceNumber").asLong())
                .toList()).isSortedAccordingTo(Comparator.reverseOrder());
        assertThat(records.body().get("records").valueStream().map(record -> record.get("messageReadable")))
                .allSatisfy(readable -> assertThat(readable.asBoolean()).isTrue());
        String sourceIban = source.text("iban");
        assertThat(records.body().get("records").get(0).path("message").path("payload").path("sourceIban")
                .asString()).isEqualTo("TR** **** **** **** **** ** " + sourceIban.substring(sourceIban.length() - 4));
        PERSONAL_DATA.values().forEach(personalData ->
                assertThat(records.body().toString()).doesNotContain(personalData));
        assertThat(refused.status()).isEqualTo(403);
        assertThat(client.readsOfTheAuditTrail().body().get("records").valueStream()).anySatisfy(read -> {
            assertThat(read.get("actorUserId").asString()).isEqualTo(client.auditorId());
            JsonNode what = read.get("message").get("payload");
            assertThat(what.get("filterCorrelationId").asString()).isEqualTo(transfer.correlationId());
            assertThat(what.get("reason").asString()).isEqualTo("AUDIT_SAMPLING");
            assertThat(what.get("returned").asInt()).isEqualTo(3);
        });
    }

    /** Only open-banking-service's relayed payments carry the OPEN_BANKING channel (ADR-0026). */
    @Test
    @Order(5)
    void customerClaimingTheOpenBankingChannel_isRefused() {
        Response source = openAccount("Ilgın Sentetik Kanal", "300.00");
        Response target = openAccount("Umut Sentetik Kanal", null);

        Response refused = client.createTransferClaimingOpenBanking(source.text("accountId"), target.text("iban"),
                remember("Umut Sentetik Kanal"), "10.00");

        assertThat(refused.status()).as(refused.body().toString()).isEqualTo(400);
        assertThat(refused.text("errorCode")).isEqualTo("CHANNEL_NOT_ALLOWED");
        assertThat(balanceOf(source)).isEqualTo("300.00");
    }

    /** The job of the running service builds the index, and the chain says when and why (ADR-0039). */
    @Test
    @Order(6)
    void theIndexBySubject_isBuiltOnce_andOnRecord() {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(client.auditRecordsOfType("AuditSubjectIndexBuilt")
                .body().path("records").valueStream()).singleElement().satisfies(record -> {
                    assertThat(record.path("actorUserId").asString()).isEqualTo("system:audit-subject-index");
                    assertThat(record.path("message").path("payload").path("reason").asString()).isEqualTo("INITIAL");
                }));
    }

    @Test
    @Order(LAST)
    void noServiceOrGatewayLogsPersonalData() {
        PERSONAL_DATA.assertNotLogged(environment);
    }

    private Response openAccount(String holderName, String openingDeposit) {
        Response account = client.openAccount(remember(holderName), remember(SyntheticTckn.next()), openingDeposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(201);
        remember(account.text("iban"));
        return account;
    }

    private String balanceOf(Response account) {
        return client.balance(account.text("accountId")).body().path("balance").path("amount").asString();
    }

    private List<String> eventTypesOf(Response request) {
        return databases.auditRecordsOfCorrelations(request.correlationId()).stream()
                .map(row -> (String) row.get("event_type")).toList();
    }

    /** audit-service keeps each message only encrypted (ADR-0014): no plaintext column, no personal data in bytes. */
    private void assertStoredEncrypted(Response request) {
        assertThat(databases.auditRecordsOfCorrelations(request.correlationId())).isNotEmpty().allSatisfy(row -> {
            assertThat(row).containsEntry("hash_format", "corebank-audit-chain/v2").containsEntry("payload", null);
            String storedBytes = new String((byte[]) row.get("payload_ciphertext"), StandardCharsets.ISO_8859_1);
            PERSONAL_DATA.values().forEach(personalData -> assertThat(storedBytes).doesNotContain(personalData));
        });
    }

    private void assertChainValid() {
        Response verification = client.verifyAuditTrail();
        assertThat(verification.status()).isEqualTo(200);
        assertThat(verification.text("status")).as(verification.body().toString()).isEqualTo("VALID");
    }

    private static String remember(String personalData) {
        return PERSONAL_DATA.remember(personalData);
    }
}
