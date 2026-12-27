package io.github.egeozdemirr.corebank.gateway.infrastructure.refusal;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Counts the refused requests nobody can be named for (ADR-0036). One record for each would let anybody without a login
 * grow the audit trail, which nothing is ever deleted from; so a flood of any size becomes one count for each path
 * template and status, of which there are a handful.
 */
final class RefusalSummaries {

    private final ConcurrentMap<Subject, RefusalSummary> open = new ConcurrentHashMap<>();

    void add(RefusedRequest request) {
        open.merge(new Subject(request.pathTemplate(), request.status()), RefusalSummary.of(request),
                RefusalSummary::plus);
    }

    /** What was counted since the last call; a request that arrives meanwhile is in this result or in the next one. */
    List<RefusalSummary> takeAll() {
        return List.copyOf(open.keySet()).stream()
                .map(open::remove)
                .filter(Objects::nonNull)
                .toList();
    }

    private record Subject(String pathTemplate, int status) {
    }
}
