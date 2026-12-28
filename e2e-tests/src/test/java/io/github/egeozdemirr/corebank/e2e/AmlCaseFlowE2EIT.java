package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.AmlClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases;
import io.github.egeozdemirr.corebank.e2e.support.ItgcClient;
import io.github.egeozdemirr.corebank.e2e.support.PersonalData;
import io.github.egeozdemirr.corebank.e2e.support.ScreenedPayee;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * An alert's way to a decision (ADR-0032), from the customer's payment to the audit trail, with the real services,
 * rights and logins. A sanctions alert becomes a case whose closure a second person approves, and not before every
 * alert of the customer is decided on; any other alert may be dismissed by one analyst.
 */
@Tag("aml")
class AmlCaseFlowE2EIT {

    private static final Duration EVENTUAL = Duration.ofSeconds(90);
    private static final String ANALYST = "amlanalyst1";
    private static final String OTHER_ANALYST = "amlanalyst2";
    private static final String SUPERVISOR = "amlsupervisor1";
    /** Two entries of the synthetic OFAC list in aml-monitor's image, so two matches; no real persons. */
    private static final String LISTED_NAME = "Kerem Ali Yaptirimoglu";
    private static final String OTHER_LISTED_NAME = "Sehriban Karacalikus";
    private static final String CLOSURE_NOTE = "Synthetic: birth date and passport number equal the list entry.";
    private static final String RETURN_NOTE = "Synthetic: another alert of the customer arrived meanwhile.";
    private static final String DISMISSAL_NOTE = "Synthetic: the customer had announced the purchase of a car.";
    private static final String CASE_CHANGED = "AmlCaseChanged";
    private static final int OK = 200;
    private static final int CREATED = 201;
    private static final int ACCEPTED = 202;
    private static final int BAD_REQUEST = 400;
    private static final int FORBIDDEN = 403;
    private static final int CONFLICT = 409;
    private static final int UNPROCESSABLE = 422;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final AmlClient aml = new AmlClient(client);
    private final Databases databases = environment.databases();
    private final PersonalData personalData = new PersonalData();
    private final List<String> correlationIds = new ArrayList<>();

    @Test
    void aSanctionsMatch_isClosedByASecondPerson_onceEveryAlertOfTheCustomerIsDecidedOn() {
        personalData.remember(CLOSURE_NOTE);
        personalData.remember(RETURN_NOTE);
        personalData.remember(LISTED_NAME);
        personalData.remember(OTHER_LISTED_NAME);
        ScreenedPayee payee = ScreenedPayee.open(client, personalData);
        String transferId = payee.receivePaymentFor(LISTED_NAME);
        String alertId = awaitUndecidedAlertOf(payee);
        assertRefused(aml.dismissAlertAs(ANALYST, alertId, DISMISSAL_NOTE), UNPROCESSABLE,
                "SANCTIONS_ALERT_NEEDS_CASE");

        Response opened = done(aml.openCaseAs(ANALYST, alertId), CREATED);
        String caseId = opened.text("caseId");
        assertThat(opened.text("customerId")).isEqualTo(payee.customerId());
        done(aml.takeCaseAs(ANALYST, caseId), OK);
        assertWhoLooksAtTheCaseIsOnRecord(payee, caseId, alertId);
        assertPartiesOpenInFull(payee, caseId, alertId, transferId);
        Response proposed = done(aml.proposeReportAs(ANALYST, caseId, CLOSURE_NOTE), OK);

        payee.receivePaymentFor(OTHER_LISTED_NAME);
        String laterAlertId = awaitUndecidedAlertOf(payee);
        assertRefused(aml.approveClosureAs(SUPERVISOR, caseId, version(proposed)), CONFLICT,
                "CUSTOMER_HAS_UNDECIDED_ALERTS");
        done(aml.sendBackAs(SUPERVISOR, caseId, version(proposed), RETURN_NOTE), OK);
        done(aml.addAlertAs(ANALYST, caseId, laterAlertId), OK);
        Response proposedAgain = done(aml.proposeReportAs(ANALYST, caseId, CLOSURE_NOTE), OK);

        assertThat(aml.approveClosureAs(ANALYST, caseId, version(proposedAgain)).status()).isEqualTo(FORBIDDEN);
        assertThat(aml.approveClosureAs(OTHER_ANALYST, caseId, version(proposedAgain)).status()).isEqualTo(FORBIDDEN);
        Response closed = done(aml.approveClosureAs(SUPERVISOR, caseId, version(proposedAgain)), OK);
        assertThat(closed.text("status")).isEqualTo("CLOSED");
        assertThat(closed.body().at("/closure/closedBy").asString()).isEqualTo(aml.staffId(SUPERVISOR));

        assertTheControlFindsNothingWrongWith(caseId);
        assertReportDraftIsMasked(caseId, alertId, laterAlertId);
        assertEveryStepIsInTheAuditTrail();
        personalData.assertNotLogged(environment);
    }

    /** R04 v1: 35 000 TRY or more out of an account within 7 days of its opening (aml-rules.yml). */
    @Test
    void anAlertOfAnotherRule_isDismissedByOneAnalyst_onTheRecord() {
        personalData.remember(DISMISSAL_NOTE);
        Response source = done(client.openAccount(personalData.remember("Umut Sentetik Araba"),
                personalData.remember(SyntheticTckn.next()), "60000.00"), CREATED);
        Response target = done(client.openAccount(personalData.remember("Pelin Sentetik Galeri"),
                personalData.remember(SyntheticTckn.next()), null), CREATED);
        Response transfer = client.createTransfer(source.text("accountId"), personalData.remember(target.text("iban")),
                "Pelin Sentetik Galeri", "40000.00");
        assertThat(transfer.status()).as(transfer.body().toString()).isIn(CREATED, ACCEPTED);
        String accountId = source.text("accountId");
        await().atMost(EVENTUAL).until(() -> aml.undecidedAlertsOnAccount(ANALYST, accountId).size() == 1);
        String alertId = aml.undecidedAlertsOnAccount(ANALYST, accountId).getFirst();

        assertThat(aml.dismissAlertAs(SUPERVISOR, alertId, DISMISSAL_NOTE).status()).isEqualTo(FORBIDDEN);
        Response dismissed = aml.dismissAlertAs(ANALYST, alertId, DISMISSAL_NOTE);

        assertThat(dismissed.status()).as(dismissed.body().toString()).isEqualTo(OK);
        assertThat(aml.alertAs(ANALYST, alertId).body().at("/summary/status").asString()).isEqualTo("DISMISSED");
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(
                databases.auditRecordsOfCorrelations(dismissed.correlationId()))
                .extracting(record -> record.get("event_type"), record -> record.get("actor_user_id"))
                .containsExactly(tuple("AmlAlertTriaged", aml.staffId(ANALYST))));
        personalData.assertNotLogged(environment);
    }

    /** The customer is known once the account's opening has reached aml-monitor, which may be after the alert. */
    private String awaitUndecidedAlertOf(ScreenedPayee payee) {
        await().atMost(EVENTUAL).until(() ->
                aml.undecidedAlertsOfCustomer(ANALYST, payee.customerId()).size() == 1);
        return aml.undecidedAlertsOfCustomer(ANALYST, payee.customerId()).getFirst();
    }

    /**
     * That a customer is under review is sensitive in itself, so every look is on record (ADR-0038): the assigned
     * analyst's with that reason by itself, anybody else's with the one they give, and none is answered without one.
     */
    private void assertWhoLooksAtTheCaseIsOnRecord(ScreenedPayee payee, String caseId, String alertId) {
        Response refused = aml.caseFileWithoutReasonAs(OTHER_ANALYST, caseId);
        assertThat(refused.status()).as(refused.body().toString()).isEqualTo(BAD_REQUEST);
        assertThat(refused.text("errorCode")).isEqualTo("VIEW_REASON_REQUIRED");

        JsonNode ownWork = viewOf(aml.caseFileWithoutReasonAs(ANALYST, caseId));
        JsonNode colleague = viewOf(aml.caseFileAs(OTHER_ANALYST, caseId));

        assertThat(ownWork.path("actorUserId").asString()).isEqualTo(aml.staffId(ANALYST));
        assertThat(ownWork.at("/payload/reasonCode").asString()).isEqualTo("ASSIGNED_CASE");
        assertThat(colleague.path("actorUserId").asString()).isEqualTo(aml.staffId(OTHER_ANALYST));
        assertThat(colleague.at("/payload/reasonCode").asString()).isEqualTo("INVESTIGATION");
        assertThat(colleague.at("/payload/resource").asString()).isEqualTo("CASE");
        assertThat(colleague.at("/payload/caseIds/0").asString()).isEqualTo(caseId);
        assertThat(colleague.at("/payload/alertIds/0").asString()).isEqualTo(alertId);
        assertThat(colleague.at("/payload/customerIds/0").asString()).isEqualTo(payee.customerId());
        assertThat(colleague.toString()).doesNotContain(personalDataValues());
        assertWhoLookedIsFoundByTheCase(caseId);
    }

    /** "Who looked at this case?" is one search, and that somebody asked is found by the next one (ADR-0039). */
    private void assertWhoLookedIsFoundByTheCase(String caseId) {
        Response search = await().atMost(EVENTUAL)
                .until(() -> client.auditRecordsAbout("CASE", caseId), answer -> answer.status() == OK);

        assertThat(search.body().path("records").valueStream()
                .filter(record -> "AmlViewed".equals(record.path("eventType").asString()))
                .map(record -> record.path("actorUserId").asString()))
                .contains(aml.staffId(ANALYST), aml.staffId(OTHER_ANALYST));
        assertThat(search.body().path("records").valueStream().map(record -> record.path("message").toString()))
                .as("nothing about anything else").allSatisfy(message -> assertThat(message).contains(caseId));
        assertThat(client.auditRecordsAbout("CASE", caseId).body().at("/records/0/eventType").asString())
                .isEqualTo("AuditRecordsRead");
    }

    private JsonNode viewOf(Response answer) {
        assertThat(answer.status()).as(answer.body().toString()).isEqualTo(OK);
        return await().atMost(EVENTUAL).until(() -> client.auditRecordsOf(answer, "AmlViewed"),
                records -> !records.isEmpty()).getFirst().path("message");
    }

    private void assertPartiesOpenInFull(ScreenedPayee payee, String caseId, String alertId, String transferId) {
        await().atMost(EVENTUAL).until(() -> aml.partiesAreKept(ANALYST, alertId));
        assertThat(aml.alertAs(ANALYST, alertId).body().toString()).doesNotContain(personalDataValues());

        Response parties = done(aml.openPartiesAs(ANALYST, caseId, transferId), OK);

        assertThat(parties.text("beneficiaryName")).isEqualTo(LISTED_NAME);
        assertThat(parties.text("targetIban")).isEqualTo(payee.iban());
    }

    /** ITGC-APP-02 reads every step of the case and has nothing against its closure (ADR-0033). */
    private void assertTheControlFindsNothingWrongWith(String caseId) {
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(databases.testedCaseSteps(caseId))
                .extracting(step -> step.get("action")).startsWith("OPENED").endsWith("CLOSED"));
        ItgcClient controls = new ItgcClient(environment);
        Instant everyStepRead = Instant.now();
        await().atMost(EVENTUAL).untilAsserted(() -> {
            JsonNode run = controls.controlRunsAs("itgcreviewer1", "ITGC-APP-02").body().path("runs").path(0);
            assertThat(Instant.parse(run.path("startedAt").asString())).isAfter(everyStepRead);
            assertThat(run.path("populationSize").asInt()).as(run.toString()).isPositive();
        });
        assertThat(controls.findingsAs("itgcreviewer1").body().path("findings").valueStream()
                .map(finding -> finding.path("subjectName").asString())).doesNotContain("closure of case " + caseId);
    }

    private void assertReportDraftIsMasked(String caseId, String... alertIds) {
        Response draft = aml.reportDraftAs(SUPERVISOR, caseId);

        assertThat(draft.status()).as(draft.body().toString()).isEqualTo(OK);
        assertThat(draft.text("status")).isEqualTo("APPROVED");
        assertThat(draft.text("notice")).containsIgnoringCase("simulated");
        assertThat(draft.body().path("alerts").valueStream()
                .map(alert -> alert.at("/summary/alertId").asString())).containsExactlyInAnyOrder(alertIds);
        assertThat(draft.body().toString()).doesNotContain(personalDataValues());
    }

    /** One record per step with the person who took it; the refused attempts changed nothing and left none. */
    private void assertEveryStepIsInTheAuditTrail() {
        String analyst = aml.staffId(ANALYST);
        String supervisor = aml.staffId(SUPERVISOR);
        await().atMost(EVENTUAL).untilAsserted(() -> assertThat(
                databases.auditRecordsOfCorrelations(correlationIds.toArray(String[]::new)))
                .extracting(record -> record.get("event_type"), record -> record.get("actor_user_id"))
                .containsExactlyInAnyOrder(
                        tuple(CASE_CHANGED, analyst),
                        tuple(CASE_CHANGED, analyst),
                        tuple("AmlPersonalDataRevealed", analyst),
                        tuple(CASE_CHANGED, analyst),
                        tuple(CASE_CHANGED, supervisor),
                        tuple(CASE_CHANGED, analyst),
                        tuple(CASE_CHANGED, analyst),
                        tuple(CASE_CHANGED, supervisor),
                        tuple("AmlEvidencePackGenerated", supervisor)));
        assertThat(client.verifyAuditTrail().text("status")).isEqualTo("VALID");
    }

    private Response done(Response response, int status) {
        assertThat(response.status()).as(response.body().toString()).isEqualTo(status);
        correlationIds.add(response.correlationId());
        return response;
    }

    private void assertRefused(Response response, int status, String errorCode) {
        assertThat(response.status()).as(response.body().toString()).isEqualTo(status);
        assertThat(response.text("errorCode")).isEqualTo(errorCode);
        correlationIds.add(response.correlationId());
    }

    private static int version(Response amlCase) {
        return amlCase.body().path("version").asInt();
    }

    private String[] personalDataValues() {
        return personalData.values().toArray(String[]::new);
    }
}
