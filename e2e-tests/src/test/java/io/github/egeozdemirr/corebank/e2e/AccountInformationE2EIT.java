package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Account information through the gateway (ADR-0026): demo-tpp reads the accounts, balances and transactions
 * customer1 consented to, and open-banking-service asks account-service over gRPC, with its lookup-only token, on
 * every read. A consent is no cached permission: what account-service says now decides.
 */
class AccountInformationE2EIT {

    private static final String HOLDER = "Ada Sentetik Okuma";
    private static final Duration EVENTUAL = Duration.ofSeconds(60);

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final Databases databases = environment.databases();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    /**
     * Ownership and status are asked again on every read: after the grant one account is closed, its reads are
     * refused and it leaves the list, and the consent's other account is still read.
     */
    @Test
    void accountClosedAfterTheGrant_isRefused_whileTheOtherAccountIsStillRead() {
        Response closing = openAccount("150.00");
        Response staying = openAccount("40.00");
        String consentId = authorisedConsentFor(List.of(closing.text("accountId"), staying.text("accountId")));

        Response listed = client.consentedAccounts(consentId);
        assertThat(listed.status()).as(listed.body().toString()).isEqualTo(200);
        assertThat(accountIds(listed)).containsExactly(closing.text("accountId"), staying.text("accountId"));
        assertThat(listed.body().path("accounts").get(0).path("iban").asString()).isEqualTo(closing.text("iban"));
        assertThat(listed.body().toString()).doesNotContain(HOLDER, "holder", "tckn");
        assertThat(client.consentedBalance(consentId, closing.text("accountId")).body().path("balance")
                .path("amount").asString()).isEqualTo("150.00");
        JsonNode firstLine = client.consentedTransactions(consentId, closing.text("accountId")).body()
                .path("transactions").get(0);
        assertThat(firstLine.path("direction").asString()).isEqualTo("CREDIT");
        assertThat(firstLine.path("amount").path("amount").asString()).isEqualTo("150.00");

        databases.closeAccount(closing.text("accountId"));

        for (Response refused : List.of(client.consentedBalance(consentId, closing.text("accountId")),
                client.consentedTransactions(consentId, closing.text("accountId")))) {
            assertThat(refused.status()).as(refused.body().toString()).isEqualTo(409);
            assertThat(refused.text("errorCode")).isEqualTo("CONSENT_ACCOUNT_NOT_AVAILABLE");
        }
        assertThat(accountIds(client.consentedAccounts(consentId))).containsExactly(staying.text("accountId"));
        Response stillRead = client.consentedBalance(consentId, staying.text("accountId"));
        assertThat(stillRead.status()).isEqualTo(200);
        assertThat(stillRead.body().path("balance").path("amount").asString()).isEqualTo("40.00");
        // Every read above, the two refused ones included, and nothing of what the answers held.
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(readsInTheAuditTrail(consentId)).hasSize(7));
        assertThat(readsInTheAuditTrail(consentId))
                .allSatisfy(read -> assertThat(read.get("actor_user_id")).isEqualTo("demo-tpp"))
                .extracting(read -> read.get("correlation_id"))
                .contains(listed.correlationId(), stillRead.correlationId());
    }

    @Test
    void unansweredOrRevokedConsent_allowsNoRead_andOtherAccountsAreNotFound() {
        Response account = openAccount("10.00");
        Response notConsented = openAccount("20.00");
        String consentId = requestConsentFor(List.of(account.text("accountId")));

        Response unanswered = client.consentedAccounts(consentId);
        assertThat(unanswered.status()).isEqualTo(403);
        assertThat(unanswered.text("errorCode")).isEqualTo("CONSENT_NOT_VALID");

        assertThat(client.authoriseConsent(consentId).status()).isEqualTo(200);
        Response outside = client.consentedBalance(consentId, notConsented.text("accountId"));
        assertThat(outside.status()).isEqualTo(404);
        assertThat(outside.body().toString()).doesNotContain(notConsented.text("iban"), "20.00");

        assertThat(client.revokeConsent(consentId).status()).isEqualTo(200);
        Response revoked = client.consentedBalance(consentId, account.text("accountId"));
        assertThat(revoked.status()).isEqualTo(403);
        assertThat(revoked.text("errorCode")).isEqualTo("CONSENT_NOT_VALID");
    }

    private List<Map<String, Object>> readsInTheAuditTrail(String consentId) {
        return databases.auditRecordsOfConsent(consentId).stream()
                .filter(row -> "AccountInformationRead".equals(row.get("event_type"))).toList();
    }

    private Response openAccount(String openingDeposit) {
        Response account = client.openAccount(HOLDER, SyntheticTckn.next(), openingDeposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(201);
        return account;
    }

    private String authorisedConsentFor(List<String> accountIds) {
        String consentId = requestConsentFor(accountIds);
        Response authorised = client.authoriseConsent(consentId);
        assertThat(authorised.status()).as(authorised.body().toString()).isEqualTo(200);
        return consentId;
    }

    private String requestConsentFor(List<String> accountIds) {
        Response requested = client.requestConsent(client.customerId(), accountIds,
                Instant.now().plus(30, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS).toString());
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(201);
        return requested.text("id");
    }

    private static List<String> accountIds(Response listed) {
        return listed.body().path("accounts").valueStream().map(account -> account.path("accountId").asString())
                .toList();
    }
}
