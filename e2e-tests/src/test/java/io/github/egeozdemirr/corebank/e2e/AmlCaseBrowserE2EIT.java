package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.AmlClient;
import io.github.egeozdemirr.corebank.e2e.support.BrowserTestRun;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.ScreenedPayee;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * The panel's AML pages in a real browser (ADR-0032): an analyst makes a case of a sanctions alert and proposes its
 * closure, a supervisor approves it and an auditor opens its notes (e2e-tests/browser/tests/aml-case.spec.ts).
 * Afterwards the services hold the case as closed, each step under the person who took it.
 */
@Tag("aml")
class AmlCaseBrowserE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(90);
    private static final String ANALYST = "amlanalyst2";
    private static final String SUPERVISOR = "amlsupervisor1";
    private static final String AUDITOR = "auditor1";
    /** On the synthetic OFAC list in aml-monitor's image; no real person. */
    private static final String LISTED_NAME = "Kerem Ali Yaptirimoglu";

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final AmlClient aml = new AmlClient(client);
    private final PersonalData personalData = new PersonalData();

    @Test
    void anAnalystAndASupervisorCloseACaseInThePanel() {
        personalData.remember(LISTED_NAME);
        ScreenedPayee payee = ScreenedPayee.open(client, personalData);
        payee.receivePaymentFor(LISTED_NAME);
        await().atMost(EVENTUAL).until(() ->
                aml.undecidedAlertsOfCustomer(ANALYST, payee.customerId()).size() == 1);
        String alertId = aml.undecidedAlertsOfCustomer(ANALYST, payee.customerId()).getFirst();
        await().atMost(EVENTUAL).until(() -> aml.partiesAreKept(ANALYST, alertId));

        BrowserTestRun run = environment.runBrowserTests("aml-case", Map.of(
                "ANALYST_USERNAME", ANALYST,
                "SUPERVISOR_USERNAME", SUPERVISOR,
                "AUDITOR_USERNAME", AUDITOR,
                "STAFF_PASSWORD", environment.passwordOf(ANALYST),
                "AUDITOR_PASSWORD", environment.passwordOf(AUDITOR),
                "ALERT_ID", alertId,
                "TARGET_IBAN", payee.iban()));

        assertThat(run.passed()).as(run.output()).isTrue();
        String caseId = aml.alertAs(ANALYST, alertId).body().at("/summary/caseId").asString();
        JsonNode closed = aml.caseFileAs(ANALYST, caseId).body().path("summary");
        assertThat(closed.path("status").asString()).isEqualTo("CLOSED");
        assertThat(closed.at("/closure/proposedBy").asString()).isEqualTo(aml.staffId(ANALYST));
        assertThat(closed.at("/closure/closedBy").asString()).isEqualTo(aml.staffId(SUPERVISOR));
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(reasonsForLookingAt(caseId))
                .as("the analyst's own case, and what the supervisor opened from the list of cases")
                .contains(tuple(aml.staffId(ANALYST), "ASSIGNED_CASE"),
                        tuple(aml.staffId(SUPERVISOR), "DECISION_REVIEW")));
        personalData.assertNotLogged(environment);
    }

    private List<Tuple> reasonsForLookingAt(String caseId) {
        return client.auditRecordsOfType("AmlViewed").body().path("records").valueStream()
                .map(record -> record.path("message"))
                .filter(view -> view.at("/payload/caseIds").toString().contains(caseId))
                .map(view -> tuple(view.path("actorUserId").asString(), view.at("/payload/reasonCode").asString()))
                .toList();
    }
}
