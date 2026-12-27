package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;

/**
 * Takes refused requests from the request threads and keeps them until they are sent. It never waits and never fails a
 * request: keeping a record must not become a way to stop the gateway (ADR-0036). Its memory has a bound, so what does
 * not fit while Kafka is away is lost, and counted.
 */
final class RefusalRecorder {

    private final BlockingQueue<RefusedRequest> waiting;
    private final RefusalSummaries summaries = new RefusalSummaries();
    private final RefusalMetrics metrics;

    RefusalRecorder(int capacity, RefusalMetrics metrics) {
        this.waiting = new ArrayBlockingQueue<>(capacity);
        this.metrics = metrics;
    }

    void record(RefusedRequest request) {
        metrics.refused(request);
        if (request.knownUser().isEmpty()) {
            summaries.add(request);
        } else if (!waiting.offer(request)) {
            metrics.lost(1);
        }
    }

    /** At most {@code limit} of the requests with a known user, the oldest first; empty if none waits. */
    List<RefusedRequest> takeRequests(int limit) {
        List<RefusedRequest> taken = new ArrayList<>();
        waiting.drainTo(taken, limit);
        return taken;
    }

    List<RefusalSummary> takeSummaries() {
        return summaries.takeAll();
    }
}
