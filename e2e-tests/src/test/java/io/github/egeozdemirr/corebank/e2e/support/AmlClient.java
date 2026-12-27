package io.github.egeozdemirr.corebank.e2e.support;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** Alerts and cases as the AML staff work on them (ADR-0032), through the gateway and with each person's own token. */
public final class AmlClient {

    private static final String ALERTS = "/api/v1/aml/alerts";
    private static final String CASES = "/api/v1/aml/cases";
    /** The API's largest page: far more alerts than one test run raises. */
    private static final String UNDECIDED_ALERTS = ALERTS + "?status=NEW&size=100&" + CorebankClient.INVESTIGATING;

    private final CorebankClient client;

    public AmlClient(CorebankClient client) {
        this.client = client;
    }

    /** The realm user id ({@code sub}) that a staff member's decisions are recorded under. */
    public String staffId(String username) {
        return client.subjectOf(username);
    }

    /** The ids of the customer's alerts nobody has decided on; empty until the customer of an alert is known. */
    public List<String> undecidedAlertsOfCustomer(String username, String customerId) {
        return undecidedAlerts(username, "customerId", customerId);
    }

    public List<String> undecidedAlertsOnAccount(String username, String accountId) {
        return undecidedAlerts(username, "accountId", accountId);
    }

    private List<String> undecidedAlerts(String username, String field, String value) {
        Response queue = readWithoutReason(username, UNDECIDED_ALERTS);
        return queue.body().path("items").valueStream()
                .filter(alert -> value.equals(alert.path(field).asString()))
                .map(alert -> alert.path("alertId").asString())
                .toList();
    }

    public Response alertAs(String username, String alertId) {
        return read(username, ALERTS + "/" + alertId);
    }

    /** Whether every party of the alert's transfers is kept, so that a case can open them (ADR-0030). */
    public boolean partiesAreKept(String username, String alertId) {
        JsonNode parties = alertAs(username, alertId).body().path("parties");
        return !parties.isEmpty()
                && parties.valueStream().allMatch(party -> "KEPT".equals(party.path("state").asString()));
    }

    public Response dismissAlertAs(String username, String alertId, String note) {
        return act(username, ALERTS + "/" + alertId + "/dismissal",
                Map.of("reasonCode", "EXPECTED_ACTIVITY", "note", note));
    }

    public Response openCaseAs(String username, String alertId) {
        return act(username, CASES, Map.of("alertId", alertId));
    }

    public Response caseFileAs(String username, String caseId) {
        return read(username, CASES + "/" + caseId);
    }

    /** As the analyst the case is assigned to may ask, whose work on it is reason enough (ADR-0038). */
    public Response caseFileWithoutReasonAs(String username, String caseId) {
        return readWithoutReason(username, CASES + "/" + caseId);
    }

    public Response takeCaseAs(String username, String caseId) {
        return act(username, CASES + "/" + caseId + "/assignment", null);
    }

    public Response addAlertAs(String username, String caseId, String alertId) {
        return act(username, CASES + "/" + caseId + "/alerts", Map.of("alertId", alertId));
    }

    public Response openPartiesAs(String username, String caseId, String transferId) {
        return act(username, CASES + "/" + caseId + "/party-reveals",
                Map.of("transferId", transferId, "reasonCode", "INVESTIGATION"));
    }

    /** Proposes to close the case with a report draft, because the party is the listed one. */
    public Response proposeReportAs(String username, String caseId, String note) {
        return act(username, CASES + "/" + caseId + "/closure-proposal",
                Map.of("outcome", "STR_DRAFTED", "reasonCode", "LISTED_PARTY", "note", note));
    }

    public Response sendBackAs(String username, String caseId, int version, String note) {
        return act(username, CASES + "/" + caseId + "/closure-return",
                Map.of("version", version, "reasonCode", "MORE_ALERTS_TO_EXAMINE", "note", note));
    }

    public Response approveClosureAs(String username, String caseId, int version) {
        return act(username, CASES + "/" + caseId + "/closure-approval", Map.of("version", version));
    }

    public Response reportDraftAs(String username, String caseId) {
        return read(username, CASES + "/" + caseId + "/report-draft");
    }

    /** One of the POSTs that open a note, a party or a key, for the reason in the body (ADR-0032, ADR-0034). */
    public Response revealAs(String username, String path, Map<String, Object> reason) {
        return act(username, path, reason);
    }

    private Response read(String username, String path) {
        return readWithoutReason(username, path + "?" + CorebankClient.INVESTIGATING);
    }

    private Response readWithoutReason(String username, String path) {
        return client.get(CorebankEnvironment.AML_MONITOR, path, client.bearer(username));
    }

    private Response act(String username, String path, Object body) {
        return client.post(CorebankEnvironment.AML_MONITOR, path, body, client.bearer(username));
    }
}
