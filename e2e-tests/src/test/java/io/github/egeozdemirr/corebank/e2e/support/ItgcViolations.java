package io.github.egeozdemirr.corebank.e2e.support;

import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The accounts that break the access rules on purpose, added by scripts/itgc-violations.sh as in the demo (ADR-0033).
 * {@link #close} deletes them.
 */
public final class ItgcViolations implements AutoCloseable {

    private static final String SCRIPT = "itgc-violations.sh";
    private static final String LIST = "itgc-violations.json";

    private final CorebankEnvironment environment;

    private ItgcViolations(CorebankEnvironment environment) {
        this.environment = environment;
        run("seed");
    }

    public static ItgcViolations seed(CorebankEnvironment environment) {
        return new ItgcViolations(environment);
    }

    /** Every finding the list says these accounts must cause. */
    public List<ExpectedFinding> expectedFindings() {
        JsonNode list = JsonMapper.builder().build()
                .readTree(environment.repositoryPath("scripts/" + LIST).toFile());
        return list.path("expectedFindings").valueStream().map(finding -> new ExpectedFinding(
                finding.path("control").asString(), finding.path("code").asString(),
                finding.path("login").asString())).toList();
    }

    /** What the script says about the findings; it fails if one is missing. */
    public String check() {
        return run("check");
    }

    /** Deletes the realm's login events, as a Keycloak made anew has none. */
    public void forgetLogins() {
        new RealmAdministrator(environment).administer("DELETE", "/events", null);
    }

    @Override
    public void close() {
        run("remove");
    }

    private String run(String command) {
        return environment.runDemoScript(SCRIPT, List.of(LIST), command, Map.of(
                "KEYCLOAK_ADMIN_USERNAME", environment.keycloakAdministrator(),
                "KEYCLOAK_ADMIN_PASSWORD", environment.keycloakAdministratorPassword(),
                "COREBANK_ITGC_USER_PASSWORD", environment.passwordOf("itgcreviewer1")));
    }

    /** A line of the list: which control finds what about whom. */
    public record ExpectedFinding(String control, String code, String login) {
    }
}
