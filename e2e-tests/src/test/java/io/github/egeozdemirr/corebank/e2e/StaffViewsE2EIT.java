package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * What staff look at, from account-service over its outbox and Kafka to the audit chain (ADR-0037): who, why and which
 * accounts, and nothing of what they saw.
 */
class StaffViewsE2EIT {

    private static final Duration RECORDED = Duration.ofSeconds(30);
    private static final String ACCOUNT_VIEWED = "AccountViewed";
    private static final String HOLDER = "Nehir Sentetik Görüntüleme";
    private static final int OK = 200;
    private static final int BAD_REQUEST = 400;
    private static final int NOT_FOUND = 404;

    private final CorebankClient client = new CorebankClient(CorebankEnvironment.get());

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    @Test
    void anAccountStaffLookAt_isOnRecordWithTheReason_andWithoutItsData() {
        Response account = client.openAccount(HOLDER, SyntheticTckn.next(), "40.00");
        String accountId = account.text("accountId");

        Response balance = client.balance(accountId, "COMPLAINT");
        Response list = client.accounts();

        assertThat(balance.status()).as(balance.body().toString()).isEqualTo(OK);
        assertThat(list.status()).as(list.body().toString()).isEqualTo(OK);
        JsonNode viewed = viewOf(balance);
        assertThat(viewed.path("actorUserId").asString()).isEqualTo(client.accountAdministratorId());
        assertThat(payload(viewed).path("resource").asString()).isEqualTo("BALANCE");
        assertThat(payload(viewed).path("outcome").asString()).isEqualTo("SHOWN");
        assertThat(payload(viewed).path("reasonCode").asString()).isEqualTo("COMPLAINT");
        assertThat(accountsOf(viewed)).containsExactly(accountId);
        assertThat(accountsOf(viewOf(list))).contains(accountId)
                .hasSameSizeAs(list.body().path("accounts").valueStream().toList());
        assertThat(client.auditRecordsOfType(ACCOUNT_VIEWED).body().toString())
                .doesNotContain(HOLDER, account.text("iban"));
    }

    @Test
    void staffWithoutAReason_seeNothing() {
        String accountId = client.openAccount(HOLDER, SyntheticTckn.next(), "40.00").text("accountId");

        Response refused = client.balanceWithoutReason(accountId);

        assertThat(refused.status()).isEqualTo(BAD_REQUEST);
        assertThat(refused.body().has("balance")).isFalse();
    }

    /** customer1's own look is no record; their look at customer2's account is one, although they get a 404. */
    @Test
    void aCustomersOwnLook_isNoRecord_andTheirLookAtSomebodyElsesAccountIs() {
        String own = client.openAccount(HOLDER, SyntheticTckn.next(), "40.00").text("accountId");
        String foreign = client.openAccountOfAnotherCustomer(HOLDER, SyntheticTckn.next(), "40.00").text("accountId");

        Response seen = client.balanceSeenByCustomer(own);
        Response refused = client.balanceSeenByCustomer(foreign);

        assertThat(seen.status()).isEqualTo(OK);
        assertThat(refused.status()).isEqualTo(NOT_FOUND);
        JsonNode record = viewOf(refused);
        assertThat(record.path("actorUserId").asString()).isEqualTo(client.makerId());
        assertThat(payload(record).path("outcome").asString()).isEqualTo("REFUSED");
        assertThat(accountsOf(record)).containsExactly(foreign);
        // Both have the same partition key, so an event of the earlier look would have arrived first.
        assertThat(viewsOf(seen)).isEmpty();
    }

    private JsonNode viewOf(Response answer) {
        return await().atMost(RECORDED).until(() -> viewsOf(answer), views -> !views.isEmpty()).getFirst();
    }

    private List<JsonNode> viewsOf(Response answer) {
        Response records = client.auditRecordsOf(answer.correlationId());
        assertThat(records.status()).as(records.body().toString()).isEqualTo(OK);
        return records.body().path("records").valueStream()
                .filter(record -> ACCOUNT_VIEWED.equals(record.path("eventType").asString()))
                .toList();
    }

    private static JsonNode payload(JsonNode record) {
        return record.path("message").path("payload");
    }

    private static List<String> accountsOf(JsonNode record) {
        return payload(record).path("accountIds").valueStream().map(JsonNode::asString).toList();
    }
}
