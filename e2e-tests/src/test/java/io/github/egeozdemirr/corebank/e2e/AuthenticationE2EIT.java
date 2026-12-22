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
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * Keycloak and the services together, through the gateway (ADR-0012, ADR-0015): a token from the repository's realm
 * is accepted, its subject is the actor all the way into the audit trail, a missing token or role is refused, a
 * customer may debit only an account of their own, and the maker of a transfer cannot approve it. A service called
 * directly, bypassing the gateway, still refuses a request without a token.
 */
class AuthenticationE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    /** accountadmin1's fixed id in infra/keycloak/realm-export.json. */
    private static final String ACCOUNT_ADMINISTRATOR_ID = "a1000000-0000-4000-8000-000000000006";
    /** customer1's and checker1's fixed ids in the same file. */
    private static final String CUSTOMER_ID = "a1000000-0000-4000-8000-000000000001";
    private static final String CHECKER_ID = "a1000000-0000-4000-8000-000000000003";
    private static final int UNAUTHORIZED = 401;
    private static final int OK = 200;
    private static final int FORBIDDEN = 403;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final CorebankClient direct = CorebankClient.direct(environment);
    private final Databases databases = environment.databases();

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void tokenSubject_isTheActorRecordedInTheAuditTrail() {
        Response account = client.openAccount("Deniz Sentetik Kimlik", SyntheticTckn.next(), null);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(201);
        assertThat(client.accountAdministratorId()).isEqualTo(ACCOUNT_ADMINISTRATOR_ID);

        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(
                databases.auditRecordsOfCorrelations(account.correlationId()))
                .extracting(record -> record.get("event_type"), record -> record.get("actor_user_id"))
                .containsExactly(Tuple.tuple("AccountOpened", ACCOUNT_ADMINISTRATOR_ID)));
    }

    /** Above the approval threshold, so the maker and the checker are two different logins. */
    @Test
    void transferMakerAndChecker_areTheTokenSubjects() {
        Response source = client.openAccount("Derya Sentetik Onay", SyntheticTckn.next(), "70000.00");
        Response target = client.openAccount("Kaan Sentetik Onay", SyntheticTckn.next(), null);
        assertThat(client.makerId()).isEqualTo(CUSTOMER_ID);
        assertThat(client.checkerId()).isEqualTo(CHECKER_ID);
        BusinessDay.of(environment).awaitRoomForOneTest();

        Response requested = client.createTransfer(source.text("accountId"), target.text("iban"),
                "Kaan Sentetik Onay", "60000.00");
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(202);
        String transferId = requested.text("transferId");
        Response approved = client.approveTransfer(transferId);

        assertThat(approved.status()).as(approved.body().toString()).isEqualTo(200);
        assertThat(approved.text("makerUserId")).isEqualTo(CUSTOMER_ID);
        assertThat(approved.text("checkerUserId")).isEqualTo(CHECKER_ID);
        await().atMost(EVENTUAL).untilAsserted(() -> {
            List<Map<String, Object>> records = databases.auditRecordsOfCorrelations(requested.correlationId(),
                    approved.correlationId());
            assertThat(records).extracting(record -> record.get("event_type"), record -> record.get("actor_user_id"))
                    .containsExactlyInAnyOrder(Tuple.tuple("TransferRequested", CUSTOMER_ID),
                            Tuple.tuple("TransferApproved", CHECKER_ID), Tuple.tuple("TransferPosted", CHECKER_ID));
            assertThat(occurredAt(records, "TransferRequested")).isBefore(occurredAt(records, "TransferApproved"));
            assertThat(occurredAt(records, "TransferApproved"))
                    .isBeforeOrEqualTo(occurredAt(records, "TransferPosted"));
        });
    }

    @Test
    void transferFromAnotherCustomersAccount_isForbiddenAndMovesNothing() {
        Response source = client.openAccountOfAnotherCustomer("Sena Sentetik Başkası", SyntheticTckn.next(),
                "1000.00");
        Response target = client.openAccount("Onur Sentetik Hedef", SyntheticTckn.next(), null);

        Response refused = client.createTransfer(source.text("accountId"), target.text("iban"),
                "Onur Sentetik Hedef", "10.00");

        assertThat(refused.status()).isEqualTo(FORBIDDEN);
        assertThat(refused.text("errorCode")).isEqualTo("SOURCE_ACCOUNT_NOT_OWNED");
        assertThat(client.balance(source.text("accountId")).body().path("balance").path("amount").asString())
                .isEqualTo("1000.00");
    }

    /**
     * The maker holds no approval role (no synthetic person holds conflicting roles), so transfer-service refuses the
     * approval before the domain's maker-checker rule is reached; the transfer waits for a checker.
     */
    @Test
    void makerApprovingOwnTransfer_isForbiddenAndMovesNothing() {
        Response source = client.openAccount("Ayşe Sentetik Yapan", SyntheticTckn.next(), "70000.00");
        Response target = client.openAccount("Emre Sentetik Alan", SyntheticTckn.next(), null);
        Response requested = client.createTransfer(source.text("accountId"), target.text("iban"),
                "Emre Sentetik Alan", "60000.00");
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(202);
        String transferId = requested.text("transferId");

        Response refused = client.approveTransferAsMaker(transferId);

        assertThat(refused.status()).isEqualTo(FORBIDDEN);
        assertThat(refused.text("errorCode")).isEqualTo("FORBIDDEN");
        assertThat(client.transfer(transferId).text("status")).isEqualTo("PENDING_APPROVAL");
        assertThat(client.balance(source.text("accountId")).body().path("balance").path("amount").asString())
                .isEqualTo("70000.00");
    }

    /** The gateway refuses it too (GatewayE2EIT); this shows the service's own check behind it. */
    @Test
    void requestBypassingTheGatewayWithoutToken_isUnauthorizedByTheService() {
        Response balance = direct.balanceWithoutToken("00000000-0000-4000-8000-000000000001");

        assertThat(balance.status()).isEqualTo(UNAUTHORIZED);
        assertThat(balance.text("errorCode")).isEqualTo("UNAUTHENTICATED");
    }

    /** The account list the management panel reads, through the gateway: who sees which accounts (ADR-0012). */
    @Test
    void accountList_showsAdministratorsEveryAccountAndCustomersOnlyTheirOwn() {
        String own = client.openAccount("Ayla Sentetik Liste", SyntheticTckn.next(), null).text("accountId");
        String foreign = client.openAccountOfAnotherCustomer("Cem Sentetik Liste", SyntheticTckn.next(), null)
                .text("accountId");

        Response everyAccount = client.accounts();
        Response customers = client.accountsSeenByCustomer();
        Response checkers = client.accountsSeenByChecker();

        assertThat(everyAccount.status()).as(everyAccount.body().toString()).isEqualTo(OK);
        assertThat(everyAccount.body().get("accounts").findValuesAsString("accountId")).contains(own, foreign);
        assertThat(customers.body().get("accounts").findValuesAsString("accountId"))
                .contains(own).doesNotContain(foreign);
        assertThat(customers.body().toString()).doesNotContainIgnoringCase("tckn");
        assertThat(checkers.status()).isEqualTo(OK);
        assertThat(checkers.body().get("accounts").isEmpty()).isTrue();
        assertThat(checkers.body().get("totalAccounts").asLong()).isZero();
    }

    @Test
    void auditVerificationWithoutAuditRead_isForbidden() {
        Response verification = client.verifyAuditTrailAsAccountAdministrator();

        assertThat(verification.status()).isEqualTo(FORBIDDEN);
        assertThat(verification.text("errorCode")).isEqualTo("FORBIDDEN");
        assertThat(verification.body().has("verifiedRecords")).isFalse();
    }
}
