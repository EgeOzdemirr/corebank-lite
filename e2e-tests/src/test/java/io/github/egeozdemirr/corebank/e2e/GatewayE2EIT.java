package io.github.egeozdemirr.corebank.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.e2e.support.CorebankClient;
import io.github.egeozdemirr.corebank.e2e.support.CorebankClient.Response;
import io.github.egeozdemirr.corebank.e2e.support.CorebankEnvironment;
import io.github.egeozdemirr.corebank.e2e.support.SyntheticTckn;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;

/**
 * The gateway in front of the real services (ADR-0015): realm tokens name it in their audience, every route leads to
 * its service with the token passed on, a request without a token never gets past it, and a user over the limit gets
 * 429. The limit test uses the environment's second gateway, which has small buckets (standard 5, transfer writes 2,
 * refilling one per second) in a Redis of its own; the other tests use the gateway with the application's limits.
 */
class GatewayE2EIT {

    private static final int OK = 200;
    private static final int CREATED = 201;
    private static final int UNAUTHORIZED = 401;
    private static final int TOO_MANY_REQUESTS = 429;
    private static final int STANDARD_BURST = 5;
    /**
     * The bucket script reads Redis's clock in whole seconds: each second boundary the requests cross refills one
     * request. Two boundaries leave room for a slow CI runner.
     */
    private static final int SECOND_BOUNDARY_REFILLS = 2;

    private final CorebankClient gateway = new CorebankClient(CorebankEnvironment.get());
    /** Only this test class's limit test uses it: its buckets are small and its Redis is its own. */
    private final CorebankClient smallLimitGateway = CorebankClient.throughSmallLimitGateway(CorebankEnvironment.get());

    @AfterAll
    static void keepLogs() {
        CorebankEnvironment.get().saveLogs(Path.of("target", "e2e-logs"));
    }

    /** Opening accounts (account-service), a transfer (transfer-service) and verification (audit-service). */
    @Test
    void routesToAllThreeServicesWithRealmTokens() {
        Response source = gateway.openAccount("Ece Sentetik Kapı", SyntheticTckn.next(), "500.00");
        Response target = gateway.openAccount("Mert Sentetik Kapı", SyntheticTckn.next(), null);
        assertThat(source.status()).as(source.body().toString()).isEqualTo(CREATED);
        assertThat(target.status()).as(target.body().toString()).isEqualTo(CREATED);

        Response transfer = gateway.createTransfer(source.text("accountId"), target.text("iban"),
                "Mert Sentetik Kapı", "25.00");
        assertThat(transfer.status()).as(transfer.body().toString()).isEqualTo(CREATED);
        assertThat(gateway.transfer(transfer.text("transferId")).status()).isEqualTo(OK);

        Response verification = gateway.verifyAuditTrail();
        assertThat(verification.status()).as(verification.body().toString()).isEqualTo(OK);
    }

    @Test
    void requestWithoutAToken_isRefusedByTheGateway() {
        Response refused = gateway.balanceWithoutToken(UUID.randomUUID().toString());

        assertThat(refused.status()).isEqualTo(UNAUTHORIZED);
        assertThat(refused.text("errorCode")).isEqualTo("UNAUTHENTICATED");
    }

    /**
     * customer2's requests are refused by transfer-service, yet each counts against customer2's bucket: the limit
     * protects the services from load, whatever the answer.
     */
    @Test
    void userOverTheLimit_getsTooManyRequests() {
        List<Response> responses = new ArrayList<>();
        while (responses.size() <= STANDARD_BURST + SECOND_BOUNDARY_REFILLS
                && (responses.isEmpty() || responses.getLast().status() != TOO_MANY_REQUESTS)) {
            responses.add(smallLimitGateway.transferSeenByAnotherCustomer(UUID.randomUUID().toString()));
        }

        assertThat(responses.subList(0, STANDARD_BURST)).extracting(Response::status)
                .doesNotContain(TOO_MANY_REQUESTS);
        assertThat(responses.getLast().status()).isEqualTo(TOO_MANY_REQUESTS);
        assertThat(responses.getLast().text("errorCode")).isEqualTo("RATE_LIMITED");
    }
}
