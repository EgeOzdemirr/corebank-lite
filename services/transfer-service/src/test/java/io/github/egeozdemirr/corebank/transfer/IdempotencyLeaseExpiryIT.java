package io.github.egeozdemirr.corebank.transfer;

import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.after;
import static io.github.egeozdemirr.corebank.transfer.support.FakeLedgerService.posted;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.assertj.MvcTestResult;

/**
 * The lease is forced to expire while the first request still runs, so the idempotency store lets a repetition
 * through. The database's unique index is the second guard: still one transfer. The late first request cannot
 * overwrite the record that the repetition stored (ADR-0006).
 */
@TestPropertySource(properties = {
    "corebank.transfer.idempotency.lease=300ms",
    "corebank.transfer.account-service.call-deadline=3s",
    "corebank.transfer.account-service.posting-budget=4s"
})
class IdempotencyLeaseExpiryIT extends TransferApiIntegrationTest {

    private static final Duration SLOW_POSTING = Duration.ofMillis(1500);

    @Test
    void repetitionAfterAnExpiredLease_isStoppedByTheDatabaseAndCannotBeOverwritten() throws Exception {
        accountService.scriptPostings(after(SLOW_POSTING, posted()));
        String key = UUID.randomUUID().toString();

        try (ExecutorService client = Executors.newSingleThreadExecutor()) {
            Future<MvcTestResult> first = client.submit(() -> create(MAKER, createBody("100.00"), key));
            TimeUnit.MILLISECONDS.sleep(700);

            MvcTestResult repetition = create(MAKER, createBody("100.00"), key);

            MvcTestResult firstResult = first.get();
            assertThat(firstResult).hasStatus(HttpStatus.CREATED);
            assertThat(repetition).hasStatus(HttpStatus.CONFLICT)
                    .hasHeader("Location", firstResult.getResponse().getHeader("Location"))
                    .bodyJson().extractingPath("$.errorCode").isEqualTo("IDEMPOTENCY_KEY_ALREADY_USED");
        }
        assertThat(transfersOfSource()).isOne();
        assertThat(accountService.postingRequests()).hasSize(1);
        assertThat(reservedToday()).isEqualByComparingTo("100.00");

        MvcTestResult later = create(MAKER, createBody("100.00"), key);
        assertThat(later).as("the record stays the repetition's: the late first request did not overwrite it")
                .hasStatus(HttpStatus.CONFLICT).hasHeader("Idempotent-Replayed", "true");
    }
}
