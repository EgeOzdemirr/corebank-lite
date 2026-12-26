package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The rules ADR-0012 sets for the Keycloak realm, checked on the file docker-compose.yml and the end-to-end tests
 * import. No container is needed: a mistake in the file is found before anyone logs in with it.
 */
class RealmExportE2EIT {

    private static final Path REALM_FILE = Path.of(System.getProperty("corebank.repository.dir", ".."),
            "infra", "keycloak", "realm-export.json");
    private static final Path HR_ROSTER = Path.of(System.getProperty("corebank.repository.dir", ".."),
            "services", "itgc-controls", "src", "main", "resources", "hr-roster.csv");

    private static final String TRANSFER_CREATE = "TRANSFER_CREATE";
    private static final String TRANSFER_APPROVE = "TRANSFER_APPROVE";
    private static final String TRANSFER_REVERSE = "TRANSFER_REVERSE";
    private static final String ACCOUNT_ADMIN = "ACCOUNT_ADMIN";
    private static final String USER_ADMIN = "USER_ADMIN";
    private static final String AUDIT_READ = "AUDIT_READ";
    private static final String LEDGER_POSTING = "LEDGER_POSTING";
    private static final String ACCOUNT_LOOKUP = "ACCOUNT_LOOKUP";
    private static final String PAYMENT_INITIATION = "PAYMENT_INITIATION";
    private static final String OB_TPP = "OB_TPP";
    private static final String AML_ANALYST = "AML_ANALYST";
    private static final String AML_SUPERVISOR = "AML_SUPERVISOR";
    private static final String ITGC_REVIEWER = "ITGC_REVIEWER";
    private static final String INFOSEC_OFFICER = "INFOSEC_OFFICER";
    private static final String ITGC_COLLECTOR = "ITGC_COLLECTOR";
    private static final String ITGC_CONTROLS = "itgc-controls";
    private static final String AUDIT_SERVICE = "audit-service";
    private static final String REALM_MANAGEMENT = "realm-management";
    private static final String ADMIN_API_SCOPE = "kc-admin-api";
    /**
     * Roles of clients, never of a person: services and the synthetic third party (ADR-0013, ADR-0026, ADR-0033).
     * {@link ItgcControlsE2EIT} keeps them equal to the service roles of itgc-controls' matrix.
     */
    static final Map<String, Set<String>> CLIENT_ROLES = Map.of(
            "transfer-service", Set.of(LEDGER_POSTING),
            "open-banking-service", Set.of(ACCOUNT_LOOKUP, PAYMENT_INITIATION),
            "demo-tpp", Set.of(OB_TPP),
            AUDIT_SERVICE, Set.of(),
            ITGC_CONTROLS, Set.of(ITGC_COLLECTOR));

    /** Every role of the realm except Keycloak's own defaults (default-roles-corebank, offline_access, ...). */
    private static final Set<String> BUSINESS_ROLES = Set.of(TRANSFER_CREATE, TRANSFER_APPROVE, TRANSFER_REVERSE,
            ACCOUNT_ADMIN, USER_ADMIN, AUDIT_READ, LEDGER_POSTING, ACCOUNT_LOOKUP, PAYMENT_INITIATION, OB_TPP,
            AML_ANALYST, AML_SUPERVISOR, ITGC_REVIEWER, INFOSEC_OFFICER, ITGC_COLLECTOR);

    /**
     * Pairs one person must never hold together (segregation of duties): who proposes never approves, and whoever
     * moves money never monitors it (ADR-0028), and whoever reviews the controls neither administers users nor works
     * AML cases, and whoever approves the reviewers' access is none of these (ADR-0033). {@link ItgcControlsE2EIT}
     * keeps them equal to itgc-controls' matrix. P4's access review adds users that break them on purpose, outside this
     * file (K13).
     */
    static final List<Set<String>> CONFLICTING_ROLES = List.of(
            Set.of(TRANSFER_CREATE, TRANSFER_APPROVE),
            Set.of(TRANSFER_REVERSE, TRANSFER_APPROVE),
            Set.of(AML_ANALYST, AML_SUPERVISOR),
            Set.of(AML_ANALYST, TRANSFER_CREATE), Set.of(AML_ANALYST, TRANSFER_APPROVE),
            Set.of(AML_ANALYST, TRANSFER_REVERSE),
            Set.of(AML_SUPERVISOR, TRANSFER_CREATE), Set.of(AML_SUPERVISOR, TRANSFER_APPROVE),
            Set.of(AML_SUPERVISOR, TRANSFER_REVERSE),
            Set.of(ITGC_REVIEWER, USER_ADMIN),
            Set.of(ITGC_REVIEWER, AML_ANALYST), Set.of(ITGC_REVIEWER, AML_SUPERVISOR),
            Set.of(INFOSEC_OFFICER, ITGC_REVIEWER), Set.of(INFOSEC_OFFICER, USER_ADMIN),
            Set.of(INFOSEC_OFFICER, AML_ANALYST), Set.of(INFOSEC_OFFICER, AML_SUPERVISOR));
    /** The AML staff's logins have a password of their own, so P1's demo password does not open monitoring. */
    private static final Set<String> AML_ROLES = Set.of(AML_ANALYST, AML_SUPERVISOR);
    private static final String AML_PASSWORD = "${COREBANK_AML_USER_PASSWORD}";
    private static final String ITGC_PASSWORD = "${COREBANK_ITGC_USER_PASSWORD}";
    private static final String INFOSEC_PASSWORD = "${COREBANK_INFOSEC_USER_PASSWORD}";

    /** The roles that have work in the management panel (ADR-0020); USER_ADMIN works in Keycloak's console. */
    private static final Set<String> PANEL_ROLES =
            Set.of(TRANSFER_APPROVE, TRANSFER_REVERSE, ACCOUNT_ADMIN, AUDIT_READ,
                    AML_ANALYST, AML_SUPERVISOR, ITGC_REVIEWER, INFOSEC_OFFICER);
    private static final String PANEL_CLIENT = "corebank-panel";
    private static final String PANEL_PLACEHOLDER = "${COREBANK_PANEL_URL}";

    private static final String CUSTOMERS_GROUP = "/customers";
    private static final String CUSTOMER_ID = "customer_id";
    private static final Pattern PLACEHOLDER = Pattern.compile("^\\$\\{[A-Z][A-Z0-9_]*}$");

    private final JsonNode realm = JsonMapper.builder().build().readTree(REALM_FILE.toFile());

    @Test
    void definesExactlyTheRolesOfTheContract() {
        Set<String> roles = names(realm.path("roles").path("realm"), "name");

        assertThat(roles).isEqualTo(BUSINESS_ROLES);
    }

    @Test
    void everySyntheticPersonHoldsExactlyOneBusinessRole() {
        Map<String, Set<String>> rolesByPerson = persons().stream()
                .collect(Collectors.toMap(user -> user.path("username").asString(), this::businessRolesOf));

        assertThat(rolesByPerson).allSatisfy((username, roles) -> assertThat(roles).as(username).hasSize(1));
    }

    @Test
    void noSyntheticPersonHoldsConflictingRoles() {
        assertThat(persons()).allSatisfy(user -> {
            Set<String> roles = businessRolesOf(user);
            assertThat(CONFLICTING_ROLES).as(user.path("username").asString())
                    .noneMatch(roles::containsAll);
        });
    }

    /**
     * Each service account holds its own roles; open-banking-service may look accounts up, never post (ADR-0013), and
     * itgc-controls may collect what its controls read, without the auditors' role, which opens notes (ADR-0033).
     * aml-monitor has no service account (ADR-0028).
     */
    @Test
    void clientRolesBelongToTheirServiceAccountsOnly() {
        Set<String> clientRoles = CLIENT_ROLES.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        assertThat(persons()).noneMatch(user -> allRolesOf(user).stream().anyMatch(clientRoles::contains));
        Map<String, Set<String>> rolesByClient = serviceAccounts().stream().collect(Collectors.toMap(
                account -> account.path("serviceAccountClientId").asString(), this::businessRolesOf));
        assertThat(rolesByClient).isEqualTo(CLIENT_ROLES);
    }

    /**
     * Whoever tests a system cannot change it (ADR-0033): two rights to read. audit-service holds the one it brings the
     * realm's events into the audit trail with (ADR-0035), and nobody else holds any.
     */
    @Test
    void onlyItgcControlsAndAuditServiceReadTheRealm_andTheyMayChangeNothing() {
        Map<String, Set<String>> realmRights = list(realm.path("users")).stream()
                .filter(user -> user.path("clientRoles").has(REALM_MANAGEMENT))
                .collect(Collectors.toMap(user -> user.path("username").asString(),
                        user -> names(user.path("clientRoles").path(REALM_MANAGEMENT))));
        assertThat(realmRights)
                .isEqualTo(Map.of("service-account-" + ITGC_CONTROLS, Set.of("view-users", "view-events"),
                        "service-account-" + AUDIT_SERVICE, Set.of("view-events")));

        JsonNode account = element(realm.path("users"), "serviceAccountClientId", ITGC_CONTROLS);
        assertThat(names(account.path("realmRoles"))).containsExactly(ITGC_COLLECTOR);
        assertThat(names(realm.path("clients"), "clientId")).doesNotContain("aml-monitor");
    }

    /** Keycloak's admin API accepts only tokens with this scope; no other client of the file may ask for it. */
    @Test
    void onlyItgcControlsAndAuditServiceMayAskForTheAdminApiScope() {
        assertThat(list(realm.path("clients"))).filteredOn(client ->
                        names(client.path("defaultClientScopes")).contains(ADMIN_API_SCOPE)
                                || names(client.path("optionalClientScopes")).contains(ADMIN_API_SCOPE))
                .map(client -> client.path("clientId").asString())
                .containsExactlyInAnyOrder(ITGC_CONTROLS, AUDIT_SERVICE);
        assertThat(list(realm.path("clients"))).allSatisfy(client ->
                assertThat(names(client.path("defaultClientScopes")))
                        .as("only when it asks for it").doesNotContain(ADMIN_API_SCOPE));
    }

    @ParameterizedTest
    @ValueSource(strings = {ITGC_CONTROLS, AUDIT_SERVICE})
    void theClientsThatReadTheRealm_onlyHaveAServiceAccount(String clientId) {
        JsonNode client = element(realm.path("clients"), "clientId", clientId);

        assertThat(client.path("publicClient").asBoolean()).isFalse();
        assertThat(client.path("serviceAccountsEnabled").asBoolean()).isTrue();
        assertThat(client.path("standardFlowEnabled").asBoolean()).isFalse();
        assertThat(client.path("implicitFlowEnabled").asBoolean()).isFalse();
        assertThat(client.path("directAccessGrantsEnabled").asBoolean()).isFalse();
    }

    /**
     * Two reviewers, since nobody reviews their own access, and two information security officers, so that whoever
     * approves a reviewer need not be approved by the same one. Neither pair's password opens any other login.
     */
    @ParameterizedTest
    @CsvSource({ITGC_REVIEWER + ", itgcreviewer, " + ITGC_PASSWORD,
        INFOSEC_OFFICER + ", infosecofficer, " + INFOSEC_PASSWORD})
    void thoseWhoDecideOnAccess_areTwoWithAPasswordOfTheirOwn(String role, String login, String password) {
        assertThat(persons()).filteredOn(user -> businessRolesOf(user).contains(role))
                .map(user -> user.path("username").asString()).containsExactlyInAnyOrder(login + "1", login + "2");
        assertThat(persons()).allSatisfy(user -> assertThat(list(user.path("credentials")))
                .as(user.path("username").asString()).allSatisfy(credential ->
                        assertThat(password.equals(credential.path("value").asString()))
                                .isEqualTo(businessRolesOf(user).contains(role))));
    }

    @Test
    void amlStaffExistAsOneAnalystPairAndASupervisor_withTheirOwnPassword() {
        Map<String, Set<String>> amlStaff = persons().stream()
                .filter(user -> businessRolesOf(user).stream().anyMatch(AML_ROLES::contains))
                .collect(Collectors.toMap(user -> user.path("username").asString(), this::businessRolesOf));
        assertThat(amlStaff).containsOnly(Map.entry("amlanalyst1", Set.of(AML_ANALYST)),
                Map.entry("amlanalyst2", Set.of(AML_ANALYST)), Map.entry("amlsupervisor1", Set.of(AML_SUPERVISOR)));

        assertThat(persons()).allSatisfy(user -> {
            boolean amlStaffMember = amlStaff.containsKey(user.path("username").asString());
            assertThat(list(user.path("credentials"))).as(user.path("username").asString())
                    .allSatisfy(credential -> assertThat(AML_PASSWORD.equals(credential.path("value").asString()))
                            .isEqualTo(amlStaffMember));
        });
    }

    /** A staff login the list does not have would be a finding of ITGC-AR-01 in every new installation (ADR-0033). */
    @Test
    void theHumanResourcesListHasEveryStaffLogin_andNoCustomer() throws IOException {
        Set<String> listed = Files.readAllLines(HR_ROSTER).stream().filter(line -> line.startsWith("E"))
                .map(line -> line.split(",")[1]).filter(login -> !login.startsWith("seeded-"))
                .collect(Collectors.toSet());

        assertThat(persons().stream().filter(user -> !names(user.path("groups")).contains(CUSTOMERS_GROUP))
                .map(user -> user.path("username").asString())).containsExactlyInAnyOrderElementsOf(listed);
    }

    @Test
    void customersGetTransferCreateOnlyThroughTheCustomersGroupAndCarryACustomerId() {
        JsonNode customersGroup = element(realm.path("groups"), "path", CUSTOMERS_GROUP);
        assertThat(names(customersGroup.path("realmRoles"))).containsExactly(TRANSFER_CREATE);

        assertThat(persons()).allSatisfy(user -> {
            boolean customer = names(user.path("groups")).contains(CUSTOMERS_GROUP);
            assertThat(names(user.path("realmRoles"))).doesNotContain(TRANSFER_CREATE);
            assertThat(user.path("attributes").has(CUSTOMER_ID)).as(user.path("username").asString())
                    .isEqualTo(customer);
        });
    }

    @Test
    void userAdminCannotGrantRolesOrManageStaff() {
        JsonNode userAdmin = element(realm.path("roles").path("realm"), "name", USER_ADMIN);
        assertThat(names(userAdmin.path("composites").path("client").path("realm-management")))
                .containsExactlyInAnyOrder("query-users", "query-groups");
        assertThat(realm.path("adminPermissionsEnabled").asBoolean()).isTrue();

        String customersGroupId = element(realm.path("groups"), "path", CUSTOMERS_GROUP).path("id").asString();
        assertThat(permissionsOn("Groups")).singleElement().satisfies(config -> {
            assertThat(config.path("resources").asString()).isEqualTo("[\"" + customersGroupId + "\"]");
            assertThat(config.path("scopes").asString()).doesNotContain("impersonate", "manage\"", "delegate");
        });
    }

    /**
     * Without this permission Keycloak hides who administers the realm behind an empty answer (ADR-0033). It opens that
     * one client, to look at, and to itgc-controls' own account.
     */
    @Test
    void onlyItgcControlsSeesTheManagementClient_andMayOnlyView() {
        assertThat(permissionsOn("Clients")).singleElement().satisfies(config -> {
            assertThat(config.path("resources").asString()).isEqualTo("[\"realm-management\"]");
            assertThat(config.path("scopes").asString()).isEqualTo("[\"view\"]");
            assertThat(config.path("applyPolicies").asString()).isEqualTo("[\"service account of itgc-controls\"]");
        });
        assertThat(element(adminPermissions(), "name", "service account of itgc-controls").path("config")
                .path("users").asString()).isEqualTo("[\"service-account-" + ITGC_CONTROLS + "\"]");
        assertThat(list(adminPermissions()).stream().filter(policy -> "scope".equals(policy.path("type").asString())))
                .as("no permission on anything else").hasSize(2);
    }

    private JsonNode adminPermissions() {
        return element(realm.path("clients"), "clientId", "admin-permissions").path("authorizationSettings")
                .path("policies");
    }

    /** The settings of the fine-grained permissions on one kind of resource. */
    private List<JsonNode> permissionsOn(String resourceType) {
        return list(adminPermissions()).stream().filter(policy -> "scope".equals(policy.path("type").asString()))
                .map(permission -> permission.path("config"))
                .filter(config -> resourceType.equals(config.path("defaultResourceType").asString())).toList();
    }

    @Test
    void recordsLoginAndAdminEventsWithDetails() {
        assertThat(realm.path("eventsEnabled").asBoolean()).isTrue();
        assertThat(realm.path("adminEventsEnabled").asBoolean()).isTrue();
        assertThat(realm.path("adminEventsDetailsEnabled").asBoolean()).isTrue();
        assertThat(realm.path("eventsExpiration").asLong()).isPositive();
        assertThat(realm.path("attributes").path("adminEventsExpiration").asString()).isNotBlank();
    }

    @Test
    void holdsNoSecretOnlyPlaceholdersFilledFromTheEnvironment() {
        List<String> secrets = list(realm.path("users")).stream()
                .flatMap(user -> list(user.path("credentials")).stream())
                .map(credential -> credential.path("value").asString())
                .collect(Collectors.toCollection(ArrayList::new));
        list(realm.path("clients")).stream()
                .filter(client -> client.has("secret"))
                .forEach(client -> secrets.add(client.path("secret").asString()));

        assertThat(secrets).isNotEmpty().allMatch(secret -> PLACEHOLDER.matcher(secret).matches());
    }

    @Test
    void userTokensCarryNoNameOrEmail() {
        assertThat(list(realm.path("clients"))).filteredOn(client -> client.has("defaultClientScopes"))
                .allSatisfy(client -> assertThat(names(client.path("defaultClientScopes")))
                        .containsExactlyInAnyOrder("basic", "roles"));
    }

    /**
     * People's tokens name the gateway and the services (ADR-0015, ADR-0012); the services' own tokens name only the
     * services they call (account-service, and transfer-service for open-banking-service's payments), never the
     * gateway. The third party's token names the gateway and the open banking API only (ADR-0026). Staff do not answer
     * consents, so the panel's tokens leave open-banking-service out.
     * itgc-controls reads through the gateway what audit-service and account-service show auditors, and no service else
     * accepts its token, aml-monitor with its notes included (ADR-0033).
     */
    @Test
    void audiencesNameTheGatewayForPeopleAndOnlyTheCalledServicesForTheServices() {
        assertThat(audiencesOf("corebank-cli")).containsExactlyInAnyOrder("gateway", "account-service",
                "transfer-service", "audit-service", "open-banking-service", "aml-monitor", ITGC_CONTROLS);
        assertThat(audiencesOf(PANEL_CLIENT))
                .containsExactlyInAnyOrder("gateway", "account-service", "transfer-service", "audit-service",
                        "aml-monitor", ITGC_CONTROLS);
        assertThat(audiencesOf("transfer-service")).containsExactly("account-service");
        assertThat(audiencesOf("open-banking-service"))
                .containsExactlyInAnyOrder("account-service", "transfer-service");
        assertThat(audiencesOf(ITGC_CONTROLS))
                .containsExactlyInAnyOrder("gateway", "account-service", "audit-service");
        assertThat(audiencesOf(AUDIT_SERVICE)).as("no service accepts its token").isEmpty();
        assertThat(audiencesOf("demo-tpp")).containsExactlyInAnyOrder("gateway", "open-banking-service");
    }

    /** A browser cannot keep a secret: a public client, the code flow with S256 and nothing else (ADR-0020). */
    @Test
    void panelClientIsPublicAndUsesOnlyTheCodeFlowWithPkce() {
        JsonNode panel = element(realm.path("clients"), "clientId", PANEL_CLIENT);

        assertThat(panel.path("publicClient").asBoolean()).isTrue();
        assertThat(panel.path("standardFlowEnabled").asBoolean()).isTrue();
        assertThat(panel.path("implicitFlowEnabled").asBoolean()).isFalse();
        assertThat(panel.path("directAccessGrantsEnabled").asBoolean()).isFalse();
        assertThat(panel.path("serviceAccountsEnabled").asBoolean()).isFalse();
        assertThat(panel.path("attributes").path("pkce.code.challenge.method").asString()).isEqualTo("S256");
        assertThat(names(panel.path("redirectUris"))).containsExactly(PANEL_PLACEHOLDER + "/*");
        assertThat(names(panel.path("webOrigins"))).containsExactly(PANEL_PLACEHOLDER);
    }

    /** Not every role of the person: a panel token never carries TRANSFER_CREATE, USER_ADMIN or LEDGER_POSTING. */
    @Test
    void panelTokensCarryTheStaffRolesOnly() {
        assertThat(element(realm.path("clients"), "clientId", PANEL_CLIENT).path("fullScopeAllowed").asBoolean())
                .isFalse();
        assertThat(names(element(realm.path("scopeMappings"), "client", PANEL_CLIENT).path("roles")))
                .isEqualTo(PANEL_ROLES);
    }

    /**
     * The panel's browser login ends in "deny access" for a person who holds none of the panel roles: one negated
     * role condition per panel role, so a role added to the token scope must be added here too.
     */
    @Test
    void panelLoginRefusesEveryoneWithoutAPanelRole() {
        String flowId = element(realm.path("clients"), "clientId", PANEL_CLIENT)
                .path("authenticationFlowBindingOverrides").path("browser").asString();
        JsonNode flow = element(realm.path("authenticationFlows"), "id", flowId);
        JsonNode staffOnly = element(realm.path("authenticationFlows"), "alias",
                element(flow.path("authenticationExecutions"), "requirement", "CONDITIONAL").path("flowAlias")
                        .asString());
        List<JsonNode> steps = list(staffOnly.path("authenticationExecutions"));

        Set<String> negatedRoles = steps.stream()
                .filter(step -> "conditional-user-role".equals(step.path("authenticator").asString()))
                .map(step -> element(realm.path("authenticatorConfig"), "alias",
                        step.path("authenticatorConfig").asString()).path("config"))
                .filter(config -> config.path("negate").asBoolean())
                .map(config -> config.path("condUserRole").asString())
                .collect(Collectors.toSet());
        assertThat(negatedRoles).isEqualTo(PANEL_ROLES);
        assertThat(steps).hasSize(PANEL_ROLES.size() + 1).allSatisfy(step ->
                assertThat(step.path("requirement").asString()).isEqualTo("REQUIRED"));
        assertThat(steps.getLast().path("authenticator").asString()).isEqualTo("deny-access-authenticator");
    }

    /** A refresh token taken from a browser is useless once the panel has used it. */
    @Test
    void refreshTokensAreSingleUse() {
        assertThat(realm.path("revokeRefreshToken").asBoolean()).isTrue();
        assertThat(realm.path("refreshTokenMaxReuse").asInt()).isZero();
    }

    private Set<String> audiencesOf(String clientId) {
        return list(element(realm.path("clients"), "clientId", clientId).path("protocolMappers")).stream()
                .filter(mapper -> "oidc-audience-mapper".equals(mapper.path("protocolMapper").asString()))
                .map(mapper -> mapper.path("config").path("included.custom.audience").asString())
                .collect(Collectors.toSet());
    }

    private List<JsonNode> persons() {
        return list(realm.path("users")).stream().filter(user -> !user.has("serviceAccountClientId")).toList();
    }

    private List<JsonNode> serviceAccounts() {
        return list(realm.path("users")).stream().filter(user -> user.has("serviceAccountClientId")).toList();
    }

    private Set<String> businessRolesOf(JsonNode user) {
        Set<String> roles = allRolesOf(user);
        roles.retainAll(BUSINESS_ROLES);
        return roles;
    }

    /** Direct realm roles and those inherited from the user's groups. */
    private Set<String> allRolesOf(JsonNode user) {
        Set<String> roles = names(user.path("realmRoles"));
        for (String groupPath : names(user.path("groups"))) {
            roles.addAll(names(element(realm.path("groups"), "path", groupPath).path("realmRoles")));
        }
        return roles;
    }

    private static JsonNode element(JsonNode array, String field, String value) {
        return list(array).stream()
                .filter(node -> value.equals(node.path(field).asString()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no element with " + field + " = " + value));
    }

    private static Set<String> names(JsonNode array, String field) {
        return list(array).stream().map(node -> node.path(field).asString()).collect(Collectors.toSet());
    }

    private static Set<String> names(JsonNode array) {
        return list(array).stream().map(JsonNode::asString).collect(Collectors.toCollection(HashSet::new));
    }

    private static List<JsonNode> list(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).toList();
    }
}
