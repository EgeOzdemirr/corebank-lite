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
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * Keycloak, account-service and audit-service together (ADR-0012): a token from the repository's realm is accepted,
 * its subject is the actor all the way into the audit trail, and a missing token or role is refused.
 */
class AuthenticationE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(60);
    /** accountadmin1's fixed id in infra/keycloak/realm-export.json. */
    private static final String ACCOUNT_ADMINISTRATOR_ID = "a1000000-0000-4000-8000-000000000006";
    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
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
                databases.auditRecordsMentioning(account.text("accountId")))
                .extracting(record -> record.get("event_type"), record -> record.get("actor_user_id"))
                .containsExactly(Tuple.tuple("AccountOpened", ACCOUNT_ADMINISTRATOR_ID)));
    }

    @Test
    void requestWithoutToken_isUnauthorized() {
        Response balance = client.balanceWithoutToken("00000000-0000-4000-8000-000000000001");

        assertThat(balance.status()).isEqualTo(UNAUTHORIZED);
        assertThat(balance.text("errorCode")).isEqualTo("UNAUTHENTICATED");
    }

    @Test
    void auditVerificationWithoutAuditRead_isForbidden() {
        Response verification = client.verifyAuditTrailAsAccountAdministrator();

        assertThat(verification.status()).isEqualTo(FORBIDDEN);
        assertThat(verification.text("errorCode")).isEqualTo("FORBIDDEN");
        assertThat(verification.body().has("verifiedRecords")).isFalse();
    }
}
