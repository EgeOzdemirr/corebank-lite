package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.BrowserTestRun;
import io.github.egeozdemirr.corebank.e2e.support.BusinessDay;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The management panel in a real browser (week 5, K9): the panel built from frontend/panel and served by its nginx,
 * Keycloak with the repository's realm, the gateway and the services. A checker signs in with PKCE and approves a
 * transfer from the approval queue (e2e-tests/browser/tests); the transfer is then posted with the checker on it.
 */
class PanelBrowserE2EIT {

    private static final String CHECKER = "checker1";
    private static final int CREATED = 201;
    private static final int ACCEPTED = 202;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);

    @Test
    void aCheckerSignsInWithPkceAndApprovesATransferFromTheQueue() {
        Response source = openAccount("Hande Sentetik Tarayici", "70000.00");
        Response target = openAccount("Ilker Sentetik Tarayici", null);
        // Building the images takes over a minute, so it comes before the request: only the browser's own run is left
        // between the request and its approval, which must be on one business day.
        environment.prepareBrowserTests();
        BusinessDay.of(environment).awaitRoomForOneTest();
        Response requested = client.createTransfer(source.text("accountId"), target.text("iban"),
                "Ilker Sentetik Tarayici", "60000.00");
        assertThat(requested.status()).as(requested.body().toString()).isEqualTo(ACCEPTED);
        assertThat(requested.text("status")).isEqualTo("PENDING_APPROVAL");

        BrowserTestRun run = environment.runBrowserTests("approval-queue", Map.of(
                "STAFF_USERNAME", CHECKER,
                "STAFF_PASSWORD", environment.demoUserPassword(),
                "TARGET_IBAN", target.text("iban")));

        assertThat(run.passed()).as(run.output()).isTrue();
        Response approved = client.transfer(requested.text("transferId"));
        assertThat(approved.text("status")).isEqualTo("POSTED");
        assertThat(approved.text("checkerUserId")).isEqualTo(client.checkerId());
    }

    private Response openAccount(String holderName, String openingDeposit) {
        Response account = client.openAccount(holderName, SyntheticTckn.next(), openingDeposit);
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        return account;
    }
}
