package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.AmlClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.MachineClient;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The AML API behind the gateway (ADR-0015, ADR-0028): the realm's AML staff log in with their own password, their
 * tokens name aml-monitor, and the gateway's /api/v1/aml/** route reaches it. The gateway checks only that a token is
 * valid; aml-monitor itself refuses a token without an AML role (403) and one that does not name it (401). A customer
 * without alerts has no score, which is how an allowed read without data answers.
 */
@Tag("aml")
class AmlApiE2EIT {

    private static final int UNAUTHORIZED = 401;
    private static final int FORBIDDEN = 403;
    private static final int NOT_FOUND = 404;

    private static final Map<String, Object> AUDIT_SAMPLE = Map.of("reasonCode", "AUDIT_SAMPLING");

    private final CorebankEnvironment environment = CorebankEnvironment.get();
    private final CorebankClient client = new CorebankClient(environment);
    private final AmlClient amlClient = new AmlClient(client);

    @ParameterizedTest
    @ValueSource(strings = {"amlanalyst1", "amlanalyst2", "amlsupervisor1"})
    void amlStaff_reachTheRiskScoresThroughTheGateway(String username) {
        Response read = client.riskScoreAs(username, UUID.randomUUID().toString());

        assertThat(read.status()).as(read.body().toString()).isEqualTo(NOT_FOUND);
        assertThat(read.text("errorCode")).isEqualTo("RISK_SCORE_NOT_FOUND");
    }

    /** Segregation of duties: staff of P1, the auditor and customers see no monitoring data. */
    @ParameterizedTest
    @ValueSource(strings = {"auditor1", "checker1", "reverser1", "accountadmin1", "useradmin1", "customer1"})
    void everyoneElse_isRefusedByAmlMonitor(String username) {
        Response read = client.riskScoreAs(username, UUID.randomUUID().toString());

        assertThat(read.status()).as(read.body().toString()).isEqualTo(FORBIDDEN);
    }

    /** demo-tpp's token passes the gateway, which it names, but not aml-monitor, which it does not (ADR-0026). */
    @Test
    void aTokenThatDoesNotNameAmlMonitor_isUnauthorised() {
        Response read = client.riskScoreAsThirdParty(UUID.randomUUID().toString());

        assertThat(read.status()).as(read.body().toString()).isEqualTo(UNAUTHORIZED);
    }

    /**
     * The auditors' role on a service account, with a token that names aml-monitor: not even that opens a note or gives
     * out a key, because no person answers for the reason (ADR-0033). The auditor gets as far as the missing case.
     */
    @Test
    void aServiceAccountWithTheAuditorsRole_opensNoNoteAndGetsNoKey() {
        String caseFile = "/api/v1/aml/cases/" + UUID.randomUUID();
        List<String> reveals = List.of(caseFile + "/note-reveals", caseFile + "/evidence-notes-key-reveals",
                "/api/v1/aml/alerts/" + UUID.randomUUID() + "/dismissal-note-reveals",
                "/api/v1/aml/sanctions-whitelist/" + UUID.randomUUID() + "/note-reveals");
        try (MachineClient machine = MachineClient.holding(environment, "AUDIT_READ",
                CorebankEnvironment.AML_MONITOR)) {
            assertThat(reveals).allSatisfy(reveal -> {
                assertThat(machine.post(reveal, AUDIT_SAMPLE).status()).as(reveal).isEqualTo(FORBIDDEN);
                assertThat(amlClient.revealAs("auditor1", reveal, AUDIT_SAMPLE).status()).as(reveal)
                        .isEqualTo(NOT_FOUND);
            });
            assertThat(machine.get(caseFile + "/evidence-pack").status()).isEqualTo(FORBIDDEN);
        }
    }
}
