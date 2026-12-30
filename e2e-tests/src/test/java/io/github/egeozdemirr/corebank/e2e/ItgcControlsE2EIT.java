package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.Databases.IndexLine;
import io.github.egeozdemirr.corebank.e2e.support.ItgcClient;
import io.github.egeozdemirr.corebank.e2e.support.ItgcClient.RealmResponse;
import io.github.egeozdemirr.corebank.e2e.support.ItgcViolations;
import io.github.egeozdemirr.corebank.e2e.support.ItgcViolations.ExpectedFinding;
import io.github.egeozdemirr.corebank.e2e.support.MachineClient;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import io.github.egeozdemirr.corebank.e2e.support.TemporaryPerson;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/**
 * itgc-controls is independent of the systems it tests (ADR-0033): its own client reads what the controls need, from
 * Keycloak and through the gateway, and every attempt to change something with the same token is refused. Its right to
 * Kafka is in {@link KafkaAccessControlE2EIT}, its database in {@link DatabaseIsolationE2EIT}.
 */
@Tag("controls")
class ItgcControlsE2EIT {

    private static final String REVIEWER = "itgcreviewer1";
    private static final int OK = 200;
    private static final int CREATED = 201;
    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final String GET = "GET";
    private static final String POST = "POST";
    private static final String PUT = "PUT";
    private static final String DELETE = "DELETE";
    private static final Map<String, Object> NOTHING = Map.of();

    /** The controls run every ten seconds here; two runs and the way to the audit trail fit easily. */
    private static final Duration CONTROL_RAN = Duration.ofSeconds(60);

    private static final String CONFLICTS = "ITGC-SOD-01";
    private static final String ACCESS = "ITGC-AR-01";
    private static final String NOT_REMOVED = "REVIEWED_ACCESS_NOT_REMOVED";
    private static final String OTHER_REVIEWER = "itgcreviewer2";
    private static final String SECURITY_OFFICER = "infosecofficer1";
    private static final String RECIPROCAL_APPROVAL = "RECIPROCAL_APPROVAL";
    private static final String CHANGES = "ITGC-CM-01";
    private static final String PRIVILEGED_ACCOUNTS = "ITGC-AR-02";
    private static final String RECONCILIATION = "ITGC-OPS-01";
    private static final String AUDIT_TRAIL = "ITGC-OPS-02";
    private static final long FIRST_RECORD = 1;
    /** Longer than CONTROL_RAN: logins must have been on record for a minute before anybody can be called unused. */
    private static final Duration LOGINS_OBSERVED = Duration.ofSeconds(150);
    private static final CorebankEnvironment ENVIRONMENT = CorebankEnvironment.get();
    private static final ItgcClient CLIENT = new ItgcClient(ENVIRONMENT);

    @ParameterizedTest
    @ValueSource(strings = {REVIEWER, "auditor1"})
    void theReviewerAndTheAuditor_readTheMatrixThroughTheGateway(String username) {
        Response matrix = CLIENT.sodMatrixAs(username);

        assertThat(matrix.status()).as(matrix.body().toString()).isEqualTo(OK);
        assertThat(conflictsIn(matrix.body()))
                .containsExactlyInAnyOrderElementsOf(RealmExportE2EIT.CONFLICTING_ROLES);
        assertThat(matrix.body().path("serviceRoles").valueStream().map(JsonNode::asString))
                .as("roles no person may hold").containsExactlyInAnyOrderElementsOf(
                        RealmExportE2EIT.CLIENT_ROLES.values().stream().flatMap(Set::stream).toList());
    }

    /** The staff whose work the controls test, and customers. */
    @ParameterizedTest
    @ValueSource(strings = {"useradmin1", "amlanalyst1", "amlsupervisor1", "checker1", "customer1"})
    void everyoneElse_isRefused(String username) {
        assertThat(CLIENT.sodMatrixAs(username).status()).isEqualTo(FORBIDDEN);
    }

    /** What the access controls need: users, each one's effective roles, the login events and who granted what. */
    @Test
    void itsClientReadsUsersTheirRolesAndTheEvents() {
        RealmResponse users = CLIENT.administerAsItgcControls(GET, "/users?max=100", null);
        assertThat(users.status()).isEqualTo(OK);
        assertThat(texts(users.body(), "username")).contains(REVIEWER, "useradmin1", "customer1");

        RealmResponse roles = CLIENT.administerAsItgcControls(GET, rolesOf("customer1") + "/composite", null);
        assertThat(roles.status()).isEqualTo(OK);
        assertThat(texts(roles.body(), "name")).as("a role held through a group").contains("TRANSFER_CREATE");

        assertThat(CLIENT.administerAsItgcControls(GET, "/events", null).status()).isEqualTo(OK);
        assertThat(CLIENT.administerAsItgcControls(GET, "/admin-events", null).status()).isEqualTo(OK);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/audit/verify", "/audit/subjects/verify", "/ops/reconciliation-runs"})
    void itsClientReadsTheAuditTrailsCheckAndTheReconciliationRuns(String path) {
        assertThat(CLIENT.readAsItgcControls(path).status()).isEqualTo(OK);
    }

    /** ITGC_COLLECTOR reads what a control needs, not what the auditors' role shows a person (ADR-0033). */
    @Test
    void itsClientReadsNoAuditRecord() {
        assertThat(CLIENT.readAsItgcControls("/audit/records").status()).isEqualTo(FORBIDDEN);
    }

    /** Every way to change who may do what, or to remove the traces of it. */
    static Stream<Arguments> changesOfTheRealm() {
        String reviewer = "/users/" + CLIENT.userId(REVIEWER);
        return Stream.of(
                Arguments.of(POST, "/users", Map.of("username", "itgc-e2e-refused")),
                Arguments.of(PUT, reviewer, Map.of("enabled", true)),
                Arguments.of(PUT, reviewer + "/reset-password",
                        Map.of("type", "password", "value", "refused", "temporary", true)),
                Arguments.of(POST, reviewer + "/logout", null),
                Arguments.of(DELETE, reviewer, null),
                Arguments.of(POST, rolesOf(REVIEWER), List.of()),
                Arguments.of(DELETE, rolesOf(REVIEWER), List.of()),
                Arguments.of(POST, "/roles", Map.of("name", "ITGC_E2E_REFUSED")),
                Arguments.of(POST, "/groups", Map.of("name", "itgc-e2e-refused")),
                Arguments.of(POST, "/clients", Map.of("clientId", "itgc-e2e-refused")),
                Arguments.of(PUT, "", Map.of("adminEventsEnabled", true)),
                Arguments.of(DELETE, "/admin-events", null),
                Arguments.of(DELETE, "/events", null));
    }

    @ParameterizedTest
    @MethodSource("changesOfTheRealm")
    void itsClientChangesNothingInKeycloak(String method, String path, Object body) {
        assertThat(CLIENT.administerAsItgcControls(method, path, body).status()).isEqualTo(FORBIDDEN);
    }

    /** account-service accepts the token, for the reconciliation runs; it shows it no account (ADR-0012). */
    @Test
    void itsClientOpensNoAccountAndSeesNone() {
        assertThat(CLIENT.postAsItgcControls("/api/v1/accounts", NOTHING).status()).isEqualTo(FORBIDDEN);

        Response accounts = CLIENT.readAsItgcControls("/api/v1/accounts");
        assertThat(accounts.status()).isEqualTo(OK);
        assertThat(accounts.body().path("accounts").isArray()).isTrue();
        assertThat(accounts.body().path("accounts")).isEmpty();
    }

    /** The token names only the services it reads. */
    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/transfers", "/api/v1/aml/cases", "/api/v1/open-banking/consents"})
    void everyOtherServiceRefusesItsToken(String path) {
        assertThat(CLIENT.readAsItgcControls(path).status()).isEqualTo(UNAUTHORIZED);
        assertThat(CLIENT.postAsItgcControls(path, NOTHING).status()).isEqualTo(UNAUTHORIZED);
    }

    /** A token that audit-service or account-service has seen does not open the user directory. */
    @Test
    void theTokenItSendsToTheServices_readsNothingInKeycloak() {
        assertThat(CLIENT.readRealmWithTheServicesToken("/users").status()).isEqualTo(UNAUTHORIZED);
    }

    /**
     * ITGC-SOD-01 on the live realm: a person with two roles the matrix keeps apart makes the control NOT_EFFECTIVE,
     * the result reaches the audit chain without naming them, and the finding is resolved once the person is gone.
     */
    @Test
    void aPersonWithConflictingRoles_isFoundAnnouncedAndResolved() {
        String login;
        try (TemporaryPerson person = TemporaryPerson.holding(ENVIRONMENT, "AML_ANALYST", "TRANSFER_CREATE")) {
            login = person.login();
            await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(stateOfFindingAbout(CONFLICTS, person.login()))
                    .isEqualTo("OPEN"));
            JsonNode run = latestRun(CONFLICTS, "NOT_EFFECTIVE");

            JsonNode details = CLIENT.controlRunAs(REVIEWER, run.path("id").asString()).body();
            assertThat(details.path("findings").valueStream()).anySatisfy(finding -> {
                assertThat(finding.path("code").asString()).isEqualTo("CONFLICTING_ROLES");
                assertThat(finding.path("subjectId").asString()).isEqualTo(person.id());
                assertThat(finding.path("matter").asString()).isEqualTo("AML_ANALYST + TRANSFER_CREATE");
            });
            assertThat(details.path("population").path("size").asInt()).isPositive();
            assertThat(details.path("sample").path("items")).isNotEmpty();
            assertAnnounced(run, person);
        }

        await().atMost(CONTROL_RAN).untilAsserted(
                () -> assertThat(stateOfFindingAbout(CONFLICTS, login)).isEqualTo("RESOLVED"));
        // ITGC-AR-01 found the same login, which no employee has, and resolves that in a run of its own.
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(
                findings().filter(finding -> login.equals(finding.path("subjectName").asString())))
                .isNotEmpty().allSatisfy(finding -> assertThat(finding.path("resolvedAt").isNull()).isFalse()));
    }

    /** The audit trail holds the verdict, the counts and the job that ran the control, and nobody's id or login. */
    private static void assertAnnounced(JsonNode run, TemporaryPerson person) {
        CorebankClient client = new CorebankClient(ENVIRONMENT);
        await().atMost(CONTROL_RAN).untilAsserted(() -> {
            Response records = client.auditRecordsOf(run.path("id").asString());
            assertThat(records.body().toString()).contains("ItgcControlRunCompleted", "system:itgc-sod-01")
                    .doesNotContain(person.id(), person.login());
        });
    }

    /**
     * ITGC-AR-02 on the live realm and database server: an account given an administrator's role is found, and so is
     * the service account of a client nobody declared, which Keycloak lists nowhere. The report names every declared
     * account's owner and who was given a role. Without the two, everything that is privileged is declared.
     */
    @Test
    void undeclaredPrivilegedAccounts_areFoundAndResolved() {
        try (TemporaryPerson person = TemporaryPerson.holding(ENVIRONMENT, "USER_ADMIN");
             MachineClient machine = MachineClient.holding(ENVIRONMENT, "AUDIT_READ", "audit-service")) {
            await().atMost(CONTROL_RAN).untilAsserted(() -> {
                assertThat(stateOfFindingAbout(PRIVILEGED_ACCOUNTS, person.login())).isEqualTo("OPEN");
                assertThat(stateOfFindingAbout(PRIVILEGED_ACCOUNTS, machine.login())).isEqualTo("OPEN");
            });
            JsonNode report = CLIENT.controlRunAs(REVIEWER, latestRun(PRIVILEGED_ACCOUNTS, "NOT_EFFECTIVE")
                    .path("id").asString()).body();

            assertThat(report.path("evidence").valueStream())
                    .anySatisfy(line -> {
                        assertThat(line.path("subjectName").asString()).isEqualTo("corebank");
                        assertThat(line.path("facts").path("privileges").asString()).contains("SUPERUSER");
                        assertThat(line.path("facts").path("owner").asString()).isNotBlank();
                        assertThat(line.path("facts").path("justification").asString())
                                .contains("administration only");
                    })
                    .anySatisfy(line -> {
                        assertThat(line.path("kind").asString()).isEqualTo("ROLE_CHANGE");
                        assertThat(line.path("subjectId").asString()).isEqualTo(person.id());
                        assertThat(line.path("facts").path("roles").asString()).isEqualTo("USER_ADMIN");
                    });
        }

        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(
                CLIENT.controlRunsAs(REVIEWER, PRIVILEGED_ACCOUNTS).body().path("runs").path(0).path("outcome")
                        .asString()).isEqualTo("EFFECTIVE"));
    }

    /**
     * The accounts seeded to break the rules, by the demo's own script: every finding its list expects is there. Then
     * the realm loses its logins, as a Keycloak made anew does. The audit trail records the loss. The test for unused
     * accounts has no answer any more and says so, and what it found before is not resolved by that.
     */
    @Test
    void everySeededViolationIsFound_andLostLoginsResolveNothing() {
        try (ItgcViolations violations = ItgcViolations.seed(ENVIRONMENT)) {
            await().atMost(LOGINS_OBSERVED).untilAsserted(() ->
                    assertThat(openFindings()).containsAll(violations.expectedFindings()));
            assertThat(violations.expectedFindings()).hasSize(5);
            assertThat(violations.check()).contains("found").doesNotContain("MISSING", "no answer");

            violations.forgetLogins();
            await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(new CorebankClient(ENVIRONMENT)
                    .auditRecordsOfType("IdentityEventsMissing").body().path("records").valueStream()
                    .map(record -> record.path("message").path("payload").path("reason").asString()))
                    .as("the audit trail says that Keycloak lost its events (ADR-0035)").contains("EVENTS_GONE"));
            await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(CLIENT.controlRunAs(REVIEWER,
                    CLIENT.controlRunsAs(REVIEWER, ACCESS).body().path("runs").path(0).path("id").asString())
                    .body().path("unavailableTests").path(0).path("test").asString()).isEqualTo("UNUSED_ACCOUNT"));
            assertThat(openFindings()).containsAll(violations.expectedFindings());
        }
    }

    /**
     * The access review through the gateway: nobody decides on their own access, nor one reviewer on
     * the other's: information security does. A removal is a
     * recommendation, so the account keeps its role until an administrator acts, and ITGC-AR-01 says so meanwhile. The
     * audit trail learns who decided, not why.
     */
    @Test
    void nobodyReviewsTheirOwnAccess_andARemovalIsFollowedUp() {
        String login;
        try (TemporaryPerson person = TemporaryPerson.holding(ENVIRONMENT, "AUDIT_READ")) {
            login = person.login();
            assertThat(CLIENT.openAccessReviewAs("auditor1").status()).as("auditors only read").isEqualTo(FORBIDDEN);
            String review = openAccessReview();

            Response own = CLIENT.decideOnAccessAs(REVIEWER, review, CLIENT.userId(REVIEWER), "KEEP");
            assertThat(own.status()).isEqualTo(FORBIDDEN);
            assertThat(own.body().path("errorCode").asString()).isEqualTo("OWN_ACCESS");
            Response colleague = CLIENT.decideOnAccessAs(OTHER_REVIEWER, review, CLIENT.userId(REVIEWER), "KEEP");
            assertThat(colleague.status()).isEqualTo(FORBIDDEN);
            assertThat(colleague.body().path("errorCode").asString()).isEqualTo("INDEPENDENT_APPROVAL_REQUIRED");
            keep(SECURITY_OFFICER, review, REVIEWER);
            assertThat(CLIENT.decideOnAccessAs(REVIEWER, review, person.id(), "REMOVE").status()).isEqualTo(CREATED);

            assertThat(CLIENT.accessReviewAs("auditor1", review).body().path("accounts").valueStream()
                    .filter(account -> account.path("decision").isObject())).hasSize(2);
            await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(openFindings())
                    .contains(new ExpectedFinding(ACCESS, NOT_REMOVED, person.login())));
            RealmResponse roles = CLIENT.administerAsItgcControls(GET,
                    "/users/" + person.id() + "/role-mappings/realm", null);
            assertThat(texts(roles.body(), "name")).as("nothing was written to Keycloak").contains("AUDIT_READ");
            await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(new CorebankClient(ENVIRONMENT)
                    .auditRecordsOf(review).body().toString()).contains("AccessReviewChanged", person.id())
                    .doesNotContain(ItgcClient.ACCESS_REASON, person.login()));
        }

        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(findings()
                .filter(finding -> NOT_REMOVED.equals(finding.path("code").asString()))
                .filter(finding -> login.equals(finding.path("subjectName").asString()))
                .map(finding -> finding.path("state").asString())).containsExactly("RESOLVED"));
    }

    /**
     * Information security approves a reviewer, who approves them in return: ITGC-AR-01 reports both, until another
     * officer decides on the reviewer.
     */
    @Test
    void twoPeopleWhoApproveEachOther_areAFindingUntilSomebodyElseDecides() {
        List<ExpectedFinding> both = Stream.of(REVIEWER, SECURITY_OFFICER)
                .map(login -> new ExpectedFinding(ACCESS, RECIPROCAL_APPROVAL, login)).toList();
        String review = openAccessReview();
        keep(SECURITY_OFFICER, review, REVIEWER);
        keep(REVIEWER, review, SECURITY_OFFICER);
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(openFindings()).containsAll(both));

        keep("infosecofficer2", openAccessReview(), REVIEWER);
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(openFindings()).doesNotContainAnyElementsOf(both));
    }

    private static String openAccessReview() {
        Response opened = CLIENT.openAccessReviewAs(REVIEWER);
        assertThat(opened.status()).as(opened.body().toString()).isEqualTo(CREATED);
        return opened.body().path("id").asString();
    }

    private static void keep(String reviewer, String review, String login) {
        Response decision = CLIENT.decideOnAccessAs(reviewer, review, CLIENT.userId(login), "KEEP");
        assertThat(decision.status()).as(decision.body().toString()).isEqualTo(CREATED);
    }

    /** It sees who holds a management role, by the realm's own permission, and nothing else of any client. */
    @Test
    void itsClientSeesTheManagementClientOnly() {
        String own = "/users/" + CLIENT.administerAsItgcControls(GET,
                "/users?exact=true&username=service-account-itgc-controls", null).body().path(0).path("id").asString();
        JsonNode management = CLIENT.administerAsItgcControls(GET, own + "/role-mappings", null).body()
                .path("clientMappings").path("realm-management");
        assertThat(texts(management.path("mappings"), "name")).containsExactlyInAnyOrder("view-users", "view-events");
        String managementClient = "/clients/" + management.path("id").asString();
        assertThat(CLIENT.administerAsItgcControls(GET, managementClient + "/roles", null).status()).isEqualTo(OK);

        assertThat(CLIENT.administerAsItgcControls(GET, "/clients", null).status()).isEqualTo(FORBIDDEN);
        assertThat(CLIENT.administerAsItgcControls(PUT, managementClient, NOTHING).status()).isEqualTo(FORBIDDEN);
        assertThat(CLIENT.administerAsItgcControls(POST, own + "/role-mappings" + managementClient, List.of())
                .status()).isEqualTo(FORBIDDEN);
    }

    /** No token for GitHub is configured here: the control says so, and the service runs the others all the same. */
    @Test
    void withoutATokenForGitHub_theChangeControlGivesNoVerdict() {
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(
                CLIENT.controlRunsAs(REVIEWER, CHANGES).body().path("runs").path(0).path("outcome").asString())
                .isEqualTo("SOURCE_UNAVAILABLE"));

        JsonNode run = latestRun(CHANGES, "SOURCE_UNAVAILABLE");
        assertThat(run.path("unavailableReason").asString()).isEqualTo("NO_TOKEN");
        assertThat(run.path("period").path("startsOn").asString()).isEqualTo("2026-12-09");
        assertThat(run.path("populationSize").asInt()).isZero();
    }

    /** ITGC-OPS-01 reads the reconciliation's runs, every ten seconds here, through the gateway with its own token. */
    @Test
    void theNightlyReconciliation_isReadThroughTheGateway() {
        await().atMost(CONTROL_RAN).untilAsserted(() -> {
            JsonNode run = CLIENT.controlRunsAs(REVIEWER, RECONCILIATION).body().path("runs").path(0);
            assertThat(run.path("outcome").asString()).as(run.toString()).isEqualTo("EFFECTIVE");
            assertThat(run.path("populationSize").asInt()).isPositive();
        });
    }

    /**
     * The controls over events have read everything their topics hold: they give a verdict on what they tested, or say
     * that there was nothing to test. Never a clean verdict on nothing.
     */
    @ParameterizedTest
    @ValueSource(strings = {"ITGC-APP-01", "ITGC-APP-02", "ITGC-DAT-01"})
    void theControlsOverEvents_judgeWhatTheyTested(String controlId) {
        await().atMost(CONTROL_RAN).untilAsserted(() ->
                assertThat(runs(controlId)).anySatisfy(run -> assertThat(isVerdict(run) || hadNothingToTest(run))
                        .as(run.toString()).isTrue()));

        assertThat(runs(controlId)).noneSatisfy(run ->
                assertThat(run.path("verdictOnEmptyPopulation").asBoolean()).isTrue());
    }

    /** ITGC-OPS-02: a record changed behind audit-service's back is a finding until the chain holds again. */
    @Test
    void aChangedAuditRecord_isFoundAndResolved() {
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(outcomes(AUDIT_TRAIL)).contains("EFFECTIVE"));

        ENVIRONMENT.databases().flipAuditCiphertextBit(FIRST_RECORD);
        try {
            await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(findings()).anySatisfy(finding -> {
                assertThat(finding.path("controlId").asString()).isEqualTo(AUDIT_TRAIL);
                assertThat(finding.path("state").asString()).isEqualTo("OPEN");
                assertThat(finding.path("matter").asString()).isEqualTo("RECORD_HASH_MISMATCH at record 1");
            }));
        } finally {
            ENVIRONMENT.databases().flipAuditCiphertextBit(FIRST_RECORD);
        }
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(
                stateOfFindingAbout(AUDIT_TRAIL, "hash chain of the audit trail")).isEqualTo("RESOLVED"));
    }

    /**
     * ITGC-OPS-02: a record hidden from the search by subject is a finding until the index has it again (ADR-0039). The
     * account is there because logins and administration are about no subject, and no other test may have run before.
     */
    @Test
    void aRecordHiddenFromTheIndex_isFoundAndResolved() {
        Response account = new CorebankClient(ENVIRONMENT).openAccountOfCustomerWithoutLogin(
                UUID.randomUUID().toString(), "Selin Sentetik Dizin", SyntheticTckn.next());
        assertThat(account.status()).as(account.body().toString()).isEqualTo(CREATED);
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(outcomes(AUDIT_TRAIL)).contains("EFFECTIVE"));

        IndexLine hidden = await().atMost(CONTROL_RAN)
                .until(ENVIRONMENT.databases()::hideFirstLineOfAuditIndex, Optional::isPresent).orElseThrow();
        try {
            await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(findings()).anySatisfy(finding -> {
                assertThat(finding.path("code").asString()).isEqualTo("AUDIT_INDEX_INCOMPLETE");
                assertThat(finding.path("state").asString()).isEqualTo("OPEN");
                assertThat(finding.path("matter").asString())
                        .isEqualTo("first at record " + hidden.sequenceNumber());
            }));
        } finally {
            ENVIRONMENT.databases().putBack(hidden);
        }
        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(
                stateOfFindingAbout(AUDIT_TRAIL, "index by subject of the audit trail")).isEqualTo("RESOLVED"));
    }

    private static List<String> outcomes(String controlId) {
        return runs(controlId).stream().map(run -> run.path("outcome").asString()).toList();
    }

    private static List<JsonNode> runs(String controlId) {
        return CLIENT.controlRunsAs(REVIEWER, controlId).body().path("runs").valueStream().toList();
    }

    private static boolean isVerdict(JsonNode run) {
        return !"SOURCE_UNAVAILABLE".equals(run.path("outcome").asString());
    }

    private static boolean hadNothingToTest(JsonNode run) {
        return "NOTHING_TO_TEST".equals(run.path("unavailableReason").asString());
    }

    private static JsonNode latestRun(String controlId, String outcome) {
        return CLIENT.controlRunsAs(REVIEWER, controlId).body().path("runs").valueStream()
                .filter(run -> outcome.equals(run.path("outcome").asString())).findFirst().orElseThrow();
    }

    private static String stateOfFindingAbout(String controlId, String login) {
        return findings().filter(finding -> controlId.equals(finding.path("controlId").asString()))
                .filter(finding -> login.equals(finding.path("subjectName").asString()))
                .map(finding -> finding.path("state").asString()).findFirst().orElse("none");
    }

    private static Stream<JsonNode> findings() {
        return CLIENT.findingsAs(REVIEWER).body().path("findings").valueStream();
    }

    private static List<ExpectedFinding> openFindings() {
        return findings().filter(finding -> "OPEN".equals(finding.path("state").asString()))
                .map(finding -> new ExpectedFinding(finding.path("controlId").asString(),
                        finding.path("code").asString(), finding.path("subjectName").asString())).toList();
    }

    /** Every control is in the report with its continuity; the auditor's first question (ADR-0033). */
    @Test
    void theReportSaysHowRegularlyEachControlRan() {
        await().atMost(CONTROL_RAN).untilAsserted(() -> {
            List<JsonNode> controls = CLIENT.controlsAs("auditor1").body().path("controls").valueStream().toList();
            assertThat(controls).extracting(control -> control.path("controlId").asString())
                    .containsExactly("ITGC-APP-01", "ITGC-APP-02", "ITGC-AR-01", "ITGC-AR-02", "ITGC-CM-01",
                            "ITGC-DAT-01", "ITGC-OPS-01", "ITGC-OPS-02", "ITGC-SOD-01");
            assertThat(controls).allSatisfy(control -> {
                assertThat(control.path("title").asString()).isNotBlank();
                assertThat(control.path("expectedIntervalSeconds").asLong()).isPositive();
                assertThat(control.at("/continuity/runs").asInt()).isPositive();
                assertThat(control.at("/continuity/longestPause/seconds").isNumber()).isTrue();
            });
        });
    }

    /**
     * A period's evidence pack (ADR-0034): the audit trail holds its digest and every key given out, and the key is an
     * auditor's only. Neither the reviewer, whose own decisions are in it, nor the service itself is given one.
     */
    @Test
    void anEvidencePackIsAnchoredInTheAuditTrail_andItsKeyIsForAuditors() {
        assertThat(CLIENT.makeEvidencePackAs(SECURITY_OFFICER).status()).isEqualTo(FORBIDDEN);
        assertThat(CLIENT.postAsItgcControls(ItgcClient.EVIDENCE_PACKS, Map.of()).status())
                .as("its token is not for its own API").isEqualTo(UNAUTHORIZED);
        Response made = CLIENT.makeEvidencePackAs(REVIEWER);
        assertThat(made.status()).as(made.body().toString()).isEqualTo(CREATED);
        String pack = made.body().path("id").asString();

        assertThat(CLIENT.evidenceKeyAs(REVIEWER, pack).status()).isEqualTo(FORBIDDEN);
        String key = CLIENT.evidenceKeyAs("auditor1", pack).body().path("key").asString();
        assertThat(key).hasSize(64);

        await().atMost(CONTROL_RAN).untilAsserted(() -> assertThat(new CorebankClient(ENVIRONMENT)
                .auditRecordsOf(pack).body().toString()).contains("ItgcEvidencePackGenerated",
                made.body().path("manifestSha256").asString(), "ItgcEvidenceKeyRevealed", "AUDIT_SAMPLING")
                .doesNotContain(key));
    }

    /** No staff reads the user directory; only the service's client does (K12). */
    @ParameterizedTest
    @ValueSource(strings = {REVIEWER, SECURITY_OFFICER, "amlanalyst1", "amlsupervisor1", "auditor1"})
    void noStaffTokenReadsTheUsersInKeycloak(String username) {
        assertThat(CLIENT.readRealmAs(username, "/users").status()).isEqualTo(UNAUTHORIZED);
    }

    private static String rolesOf(String username) {
        return "/users/" + CLIENT.userId(username) + "/role-mappings/realm";
    }

    private static List<Set<String>> conflictsIn(JsonNode matrix) {
        return matrix.path("conflicts").valueStream().map(conflict -> conflict.path("roles").valueStream()
                .map(JsonNode::asString).collect(Collectors.toSet())).toList();
    }

    private static List<String> texts(JsonNode array, String field) {
        return array.valueStream().map(element -> element.path(field).asString()).toList();
    }
}
