package io.github.egeozdemirr.corebank.e2e;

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
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * Payment initiation through the gateway (ADR-0026): demo-tpp initiates a payment under a consent with the
 * PAYMENT_INITIATION scope, customer1 authorises it, open-banking-service asks transfer-service for the transfer as
 * customer1 with its own token, and transfer-service applies its own ownership check, limits and maker-checker. The
 * third party follows the transfer; the payee is erased from open-banking-service once the payment is final. Each test
 * debits a fresh account, so the daily limits of the tests do not add up. The authorisation window is 15 seconds here.
 */
class PaymentInitiationE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    private static final List<String> PAYMENTS = List.of("PAYMENT_INITIATION");
    private static final String PAYEE = "Mert Sentetik Alacaklı";

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final Databases databases = environment.databases();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void paymentBelowTheThreshold_isPosted_andAuditedWithTheCustomerAsMaker() {
        Response debtor = openAccountOfCustomer("5000.00");
        Response payee = openPayeeAccount();
        String consentId = authorisedConsent(debtor, PAYMENTS);
        String paymentId = requestPayment(consentId, debtor, payee, "1250.00");

        Response authorised = client.authorisePayment(paymentId);

        assertThat(authorised.status()).as(authorised.body().toString()).isEqualTo(200);
        assertThat(authorised.text("status")).isEqualTo("AUTHORISED");
        String transferId = authorised.text("transferId");
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(client.paymentSeenByTpp(paymentId).body()
                .path("transfer").path("status").asString()).isEqualTo("POSTED"));
        assertThat(balanceOf(debtor)).isEqualTo("3750.00");
        assertThat(balanceOf(payee)).isEqualTo("1250.00");
        Response transfer = client.transfer(transferId);
        assertThat(transfer.text("channel")).isEqualTo("OPEN_BANKING");
        assertThat(transfer.text("makerUserId")).isEqualTo(client.makerId());
        assertThat(transfer.body().path("checkerUserId").isNull()).isTrue();
        assertThat(databases.paymentKeepsItsPayee(paymentId)).isFalse();

        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(auditOf(authorised.correlationId()))
                .containsExactlyInAnyOrder(
                        Map.of("event_type", "TransferRequested", "actor_user_id", client.makerId()),
                        Map.of("event_type", "TransferApproved", "actor_user_id", client.makerId()),
                        Map.of("event_type", "TransferPosted", "actor_user_id", client.makerId()),
                        Map.of("event_type", "PaymentInitiated", "actor_user_id", client.customerId())));
    }

    @Test
    void paymentAboveTheThreshold_waitsForAChecker_andTheTppSeesItPosted() {
        Response debtor = openAccountOfCustomer("100000.00");
        String consentId = authorisedConsent(debtor, PAYMENTS);
        String paymentId = requestPayment(consentId, debtor, openPayeeAccount(), "60000.00");
        BusinessDay.of(environment).awaitRoomForOneTest();

        Response authorised = client.authorisePayment(paymentId);

        assertThat(authorised.text("status")).as(authorised.body().toString()).isEqualTo("AUTHORISED");
        assertThat(client.paymentSeenByTpp(paymentId).body().path("transfer").path("status").asString())
                .isEqualTo("PENDING_APPROVAL");
        Response approved = client.approveTransfer(authorised.text("transferId"));
        assertThat(approved.status()).as(approved.body().toString()).isEqualTo(200);
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(client.paymentSeenByTpp(paymentId).body()
                .path("transfer").path("status").asString()).isEqualTo("POSTED"));
        assertThat(client.transfer(authorised.text("transferId")).text("checkerUserId"))
                .isEqualTo(client.checkerId());
    }

    @Test
    void sameIdempotencyKey_returnsTheSamePayment() {
        Response debtor = openAccountOfCustomer("5000.00");
        Response payee = openPayeeAccount();
        String consentId = authorisedConsent(debtor, PAYMENTS);
        String key = UUID.randomUUID().toString();

        Response first = client.requestPayment(key, consentId, debtor.text("accountId"), payee.text("iban"), PAYEE,
                "10.00");
        Response repeated = client.requestPayment(key, consentId, debtor.text("accountId"), payee.text("iban"),
                PAYEE, "10.00");
        Response changed = client.requestPayment(key, consentId, debtor.text("accountId"), payee.text("iban"),
                PAYEE, "20.00");

        assertThat(first.status()).as(first.body().toString()).isEqualTo(201);
        assertThat(repeated.status()).isEqualTo(200);
        assertThat(repeated.text("id")).isEqualTo(first.text("id"));
        assertThat(changed.status()).isEqualTo(409);
        assertThat(changed.text("errorCode")).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    void consentWithoutTheScope_orRevoked_isForbidden() {
        Response debtor = openAccountOfCustomer("5000.00");
        Response payee = openPayeeAccount();
        String informationOnly = authorisedConsent(debtor, List.of("ACCOUNT_INFORMATION"));
        String revoked = authorisedConsent(debtor, PAYMENTS);
        assertThat(client.revokeConsent(revoked).status()).isEqualTo(200);

        Response withoutScope = client.requestPayment(UUID.randomUUID().toString(), informationOnly,
                debtor.text("accountId"), payee.text("iban"), PAYEE, "10.00");
        Response underRevoked = client.requestPayment(UUID.randomUUID().toString(), revoked,
                debtor.text("accountId"), payee.text("iban"), PAYEE, "10.00");

        assertThat(withoutScope.status()).isEqualTo(403);
        assertThat(withoutScope.text("errorCode")).isEqualTo("CONSENT_SCOPE_MISSING");
        assertThat(underRevoked.status()).isEqualTo(403);
        assertThat(underRevoked.text("errorCode")).isEqualTo("CONSENT_NOT_VALID");
    }

    /** customer1's consent does not cover customer2's account: no payment from it is received. */
    @Test
    void anotherCustomersAccount_isAConflict() {
        Response debtor = openAccountOfCustomer("5000.00");
        String consentId = authorisedConsent(debtor, PAYMENTS);
        Response foreign = client.openAccountOfAnotherCustomer("Deniz Sentetik Yabancı", SyntheticTckn.next(),
                "5000.00");

        Response refused = client.requestPayment(UUID.randomUUID().toString(), consentId,
                foreign.text("accountId"), openPayeeAccount().text("iban"), PAYEE, "10.00");

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.text("errorCode")).isEqualTo("PAYMENT_ACCOUNT_NOT_AVAILABLE");
        assertThat(refused.body().toString()).doesNotContain(foreign.text("accountId"));
        assertThat(balanceOf(foreign)).isEqualTo("5000.00");
    }

    @Test
    void rejectedPayment_createsNoTransfer_andIsErased() {
        Response debtor = openAccountOfCustomer("5000.00");
        Response payee = openPayeeAccount();
        String consentId = authorisedConsent(debtor, PAYMENTS);
        String paymentId = requestPayment(consentId, debtor, payee, "10.00");
        assertThat(client.paymentOfCustomer(paymentId).text("creditorIban")).isEqualTo(payee.text("iban"));
        assertThat(client.paymentSeenByAnotherCustomer(paymentId).status()).isEqualTo(404);

        Response rejected = client.rejectPayment(paymentId);

        assertThat(rejected.status()).isEqualTo(200);
        assertThat(rejected.text("status")).isEqualTo("REJECTED");
        assertThat(rejected.body().path("transferId").isNull()).isTrue();
        assertThat(client.authorisePayment(paymentId).status()).isEqualTo(409);
        assertThat(balanceOf(debtor)).isEqualTo("5000.00");
        assertThat(databases.paymentKeepsItsPayee(paymentId)).isFalse();
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(paymentAudit(paymentId))
                .containsExactly(Map.of("event_type", "PaymentClosed", "actor_user_id", client.customerId())));
    }

    /** transfer-service refuses the third 90 000.00 of one day (daily limit 250 000.00); nothing is debited. */
    @Test
    void paymentOverTheDailyLimit_failsWithTheCode_andIsErased() {
        Response debtor = openAccountOfCustomer("100000.00");
        Response payee = openPayeeAccount();
        BusinessDay.of(environment).awaitRoomForOneTest();
        for (int transfer = 0; transfer < 2; transfer++) {
            Response pending = client.createTransfer(debtor.text("accountId"), payee.text("iban"), PAYEE,
                    "90000.00");
            assertThat(pending.text("status")).as(pending.body().toString()).isEqualTo("PENDING_APPROVAL");
        }
        String consentId = authorisedConsent(debtor, PAYMENTS);
        String paymentId = requestPayment(consentId, debtor, payee, "90000.00");

        Response failed = client.authorisePayment(paymentId);

        assertThat(failed.status()).as(failed.body().toString()).isEqualTo(200);
        assertThat(failed.text("status")).isEqualTo("FAILED");
        Response seen = client.paymentSeenByTpp(paymentId);
        assertThat(seen.text("status")).isEqualTo("FAILED");
        assertThat(seen.text("failureReason")).isEqualTo("DAILY_LIMIT_EXCEEDED");
        assertThat(seen.body().path("transfer").isNull()).isTrue();
        assertThat(databases.paymentKeepsItsPayee(paymentId)).isFalse();
        assertThat(balanceOf(debtor)).isEqualTo("100000.00");
    }

    private Response openAccountOfCustomer(String deposit) {
        Response account = client.openAccount("Ada Sentetik Ödeyen", SyntheticTckn.next(), deposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(201);
        return account;
    }

    private Response openPayeeAccount() {
        Response account = client.openAccountOfAnotherCustomer(PAYEE, SyntheticTckn.next(), null);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(201);
        return account;
    }

    private String authorisedConsent(Response account, List<String> scopes) {
        Response requested = client.requestConsent(client.customerId(), List.of(account.text("accountId")),
                Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString(), scopes);
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
        Response authorised = client.authoriseConsent(requested.text("id"));
        assertThat(authorised.status()).as(authorised.body().toString()).isEqualTo(200);
        return requested.text("id");
    }

    private String requestPayment(String consentId, Response debtor, Response payee, String amount) {
        Response requested = client.requestPayment(UUID.randomUUID().toString(), consentId,
                debtor.text("accountId"), payee.text("iban"), PAYEE, amount);
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
        assertThat(requested.text("status")).isEqualTo("RECEIVED");
        assertThat(requested.body().toString()).doesNotContain(payee.text("iban"));
        return requested.text("id");
    }

    private String balanceOf(Response account) {
        return client.balance(account.text("accountId")).body().path("balance").path("amount").asString();
    }

    private List<Map<String, Object>> auditOf(String correlationId) {
        return databases.auditRecordsOfCorrelations(correlationId).stream()
                .map(row -> Map.of("event_type", row.get("event_type"), "actor_user_id", row.get("actor_user_id")))
                .toList();
    }

    private List<Map<String, Object>> paymentAudit(String paymentId) {
        return databases.auditRecordsOfPayment(paymentId).stream()
                .map(row -> Map.of("event_type", row.get("event_type"), "actor_user_id", row.get("actor_user_id")))
                .toList();
    }
}
