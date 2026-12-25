package io.github.egeozdemirr.corebank.itgc.infrastructure.operations;

import io.github.egeozdemirr.corebank.itgc.application.ReconciliationRuns;
import io.github.egeozdemirr.corebank.itgc.domain.operations.ReconciliationRun;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;

/** Every page of account-service's reconciliation runs, the latest first (ADR-0023). */
@Component
class GatewayReconciliationRuns implements ReconciliationRuns {

    private static final ParameterizedTypeReference<Page> PAGE = new ParameterizedTypeReference<>() { };
    private static final String PATH = "/ops/reconciliation-runs?page={page}&size={size}";

    private final GatewayReader gateway;
    private final int pageSize;

    GatewayReconciliationRuns(GatewayReader gateway, OperationsProperties properties) {
        this.gateway = gateway;
        this.pageSize = properties.pageSize();
    }

    /**
     * A run that finishes meanwhile moves the others back by one, so a page may repeat a run but never skip one. An
     * answer with fewer runs than it announces is not the whole population.
     */
    @Override
    public List<ReconciliationRun> all() {
        SequencedMap<UUID, ReconciliationRun> runs = new LinkedHashMap<>();
        Page page = page(0);
        long announced = page.totalRuns();
        for (int next = 1; !page.runs().isEmpty(); next++) {
            page.runs().forEach(run -> runs.put(run.runId(), run.toRun()));
            page = page(next);
        }
        if (runs.size() < announced) {
            throw GatewayReader.unexpectedAnswer();
        }
        return List.copyOf(runs.values());
    }

    private Page page(int number) {
        Page page = gateway.read(PAGE, PATH, number, pageSize);
        if (page.runs() == null || page.totalRuns() == null) {
            throw GatewayReader.unexpectedAnswer();
        }
        return page;
    }

    private record Page(List<Run> runs, Long totalRuns) { }

    private record Run(UUID runId, Instant finishedAt, Boolean balanced, long accountsChecked, long postingsChecked) {

        ReconciliationRun toRun() {
            if (runId == null || finishedAt == null || balanced == null) {
                throw GatewayReader.unexpectedAnswer();
            }
            return new ReconciliationRun(runId, finishedAt, balanced, accountsChecked, postingsChecked);
        }
    }
}
