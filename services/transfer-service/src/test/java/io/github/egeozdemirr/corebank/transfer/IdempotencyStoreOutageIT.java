package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.transfer.support.RedisTestContainer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.test.annotation.DirtiesContext;

/** Fail closed: with Redis down, write requests are refused with 503 and nothing is processed (ADR-0006). */
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class IdempotencyStoreOutageIT extends TransferApiIntegrationTest {

    @Autowired
    private RedisTestContainer redisContainer;

    @Test
    void unreachableStore_refusesWritesAndProcessesNothing() {
        redisContainer.stop();

        assertThat(create("100.00")).hasStatus(HttpStatus.SERVICE_UNAVAILABLE)
                .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_STORE_UNAVAILABLE");
        assertThat(transfersOfSource()).isZero();
        assertThat(accountService.postingRequests()).isEmpty();
    }
}
