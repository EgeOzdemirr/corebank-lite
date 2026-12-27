package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RefusalSummariesTest {

    private static final Instant NOON = Instant.parse("2026-12-27T12:00:00Z");
    private static final String ACCOUNTS = "/api/v1/accounts/**";
    private static final String AUDIT = "/audit/**";

    private final RefusalSummaries summaries = new RefusalSummaries();

    @Test
    void countsEachPathTemplateAndStatusByItself() {
        summaries.add(refused(ACCOUNTS, 401, NOON));
        summaries.add(refused(ACCOUNTS, 401, NOON.plusSeconds(20)));
        summaries.add(refused(ACCOUNTS, 403, NOON));
        summaries.add(refused(AUDIT, 401, NOON));

        assertThat(summaries.takeAll()).containsExactlyInAnyOrder(
                new RefusalSummary(ACCOUNTS, 401, 2, NOON, NOON.plusSeconds(20)),
                new RefusalSummary(ACCOUNTS, 403, 1, NOON, NOON),
                new RefusalSummary(AUDIT, 401, 1, NOON, NOON));
    }

    /** Requests end on several threads, in no fixed order. */
    @Test
    void keepsTheEarliestAndTheLatestTime_whateverTheOrder() {
        summaries.add(refused(ACCOUNTS, 401, NOON.plusSeconds(10)));
        summaries.add(refused(ACCOUNTS, 401, NOON.plusSeconds(30)));
        summaries.add(refused(ACCOUNTS, 401, NOON));

        assertThat(summaries.takeAll())
                .containsExactly(new RefusalSummary(ACCOUNTS, 401, 3, NOON, NOON.plusSeconds(30)));
    }

    @Test
    void whatWasTaken_isNotCountedAgain() {
        summaries.add(refused(ACCOUNTS, 401, NOON));
        summaries.takeAll();

        assertThat(summaries.takeAll()).isEmpty();
    }

    @Test
    void losesNoRequest_thatArrivesWhileTheCountIsTaken() {
        int threads = 4;
        int requestsPerThread = 5_000;
        List<RefusalSummary> taken = new ArrayList<>();
        try (ExecutorService callers = Executors.newFixedThreadPool(threads)) {
            IntStream.range(0, threads).forEach(caller -> callers.submit(() -> IntStream.range(0, requestsPerThread)
                    .forEach(request -> summaries.add(refused(ACCOUNTS, 401, NOON)))));
            callers.shutdown();
            while (!callers.isTerminated()) {
                taken.addAll(summaries.takeAll());
            }
        }
        taken.addAll(summaries.takeAll());

        assertThat(taken.stream().mapToInt(RefusalSummary::count).sum()).isEqualTo(threads * requestsPerThread);
    }

    private static RefusedRequest refused(String pathTemplate, int status, Instant refusedAt) {
        return new RefusedRequest(null, "GET", pathTemplate, status, "correlation-1", refusedAt);
    }
}
