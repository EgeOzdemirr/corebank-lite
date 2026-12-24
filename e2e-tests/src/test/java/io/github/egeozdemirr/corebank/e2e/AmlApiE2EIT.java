package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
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

    private final CorebankClient client = new CorebankClient(CorebankEnvironment.get());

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
}
