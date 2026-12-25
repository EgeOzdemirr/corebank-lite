package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.PanelLogin;
import io.github.egeozdemirr.corebank.e2e.support.PanelLogin.SignIn;
import io.github.egeozdemirr.corebank.e2e.support.PanelLogin.TokenAnswer;
import java.util.List;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

/**
 * The management panel's Keycloak client against the repository's realm (ADR-0020): staff log in with the
 * authorization code flow and PKCE and get a token with their own staff role only; anyone else is refused at the
 * login form; the code is worthless without the browser's verifier; and a refresh token works once.
 */
class PanelLoginE2EIT {

    private static final String REFUSAL = "Only staff can sign in to the management panel.";
    private static final int OK = 200;
    private static final int BAD_REQUEST = 400;

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final PanelLogin panel = new PanelLogin(environment);

    @ParameterizedTest
    @CsvSource({
        "checker1, TRANSFER_APPROVE",
        "reverser1, TRANSFER_REVERSE",
        "accountadmin1, ACCOUNT_ADMIN",
        "auditor1, AUDIT_READ",
        "amlanalyst1, AML_ANALYST",
        "amlsupervisor1, AML_SUPERVISOR",
        "itgcreviewer1, ITGC_REVIEWER",
        "infosecofficer1, INFOSEC_OFFICER"
    })
    void staff_getATokenForTheGatewayAndServicesWithTheirOwnStaffRoleOnly(String username, String role) {
        SignIn signIn = panel.signIn(username);
        assertThat(signIn.code()).as(signIn.page()).isPresent();

        TokenAnswer token = panel.redeem(signIn);

        assertThat(token.status()).as(token.body().toString()).isEqualTo(OK);
        JsonNode claims = panel.claimsOf(token.accessToken());
        assertThat(claims.path("azp").asString()).isEqualTo(PanelLogin.CLIENT_ID);
        assertThat(texts(claims.path("aud")))
                .containsExactlyInAnyOrder("gateway", "account-service", "transfer-service", "audit-service",
                        "aml-monitor", "itgc-controls");
        assertThat(texts(claims.path("realm_access").path("roles"))).containsExactly(role);
        assertThat(claims.has("name") || claims.has("email") || claims.has("customer_id")).isFalse();
    }

    /** A customer and the user administrator have no work in the panel (K2: staff only). */
    @ParameterizedTest
    @ValueSource(strings = {"customer1", "useradmin1"})
    void peopleWithoutAStaffRole_areRefusedAtTheLoginForm(String username) {
        SignIn signIn = panel.signIn(username);

        assertThat(signIn.code()).isEmpty();
        assertThat(signIn.page()).contains(REFUSAL);
    }

    /** The panel's AML pages: the token names aml-monitor, and only AML staff get an answer (ADR-0032). */
    @ParameterizedTest
    @CsvSource({"amlanalyst1, 200", "amlsupervisor1, 200", "checker1, 403"})
    void panelToken_readsTheAlertQueueForAmlStaffOnly(String username, int status) {
        TokenAnswer token = panel.redeem(panel.signIn(username));

        assertThat(new CorebankClient(environment).newAlertsWith(token.accessToken()).status()).isEqualTo(status);
    }

    /** The panel's control reports: the token names itgc-controls (ADR-0033). */
    @ParameterizedTest
    @CsvSource({"itgcreviewer1, 200", "auditor1, 200", "amlanalyst1, 403"})
    void panelToken_readsTheControlsForTheReviewerAndAuditorsOnly(String username, int status) {
        TokenAnswer token = panel.redeem(panel.signIn(username));

        assertThat(new CorebankClient(environment).controlsWith(token.accessToken()).status()).isEqualTo(status);
    }

    @Test
    void panelToken_isAcceptedThroughTheGateway() {
        TokenAnswer token = panel.redeem(panel.signIn("auditor1"));

        assertThat(new CorebankClient(environment).verifyAuditTrailWith(token.accessToken()).status()).isEqualTo(OK);
    }

    @Test
    void codeWithoutTheVerifier_isNotRedeemed() {
        TokenAnswer token = panel.redeemWithoutVerifier(panel.signIn("checker1"));

        assertThat(token.status()).isEqualTo(BAD_REQUEST);
        assertThat(token.error()).isEqualTo("invalid_grant");
    }

    @Test
    void passwordGrant_isNotAllowed() {
        TokenAnswer token = panel.passwordGrant("checker1");

        assertThat(token.error()).isEqualTo("unauthorized_client");
    }

    @Test
    void redirectAnywhereButThePanel_isRefused() {
        assertThat(panel.authorizationStatusFor("http://attacker.test/")).isEqualTo(BAD_REQUEST);
    }

    /** Rotation: a refresh token stolen from the browser is useless once the panel has used it. */
    @Test
    void refreshToken_worksOnce() {
        String refreshToken = panel.redeem(panel.signIn("checker1")).refreshToken();

        assertThat(panel.refresh(refreshToken).status()).isEqualTo(OK);
        TokenAnswer reused = panel.refresh(refreshToken);
        assertThat(reused.status()).isEqualTo(BAD_REQUEST);
        assertThat(reused.error()).isEqualTo("invalid_grant");
    }

    private static List<String> texts(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asString).toList();
    }
}
