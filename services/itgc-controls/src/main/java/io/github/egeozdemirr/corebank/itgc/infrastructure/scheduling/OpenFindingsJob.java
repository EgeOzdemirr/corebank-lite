package io.github.egeozdemirr.corebank.itgc.infrastructure.scheduling;

import io.github.egeozdemirr.corebank.itgc.application.ControlRunQueryService;
import io.github.egeozdemirr.corebank.itgc.application.ItgcControl;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlId;
import io.github.egeozdemirr.corebank.jobs.ScheduledJobMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.MultiGauge;
import io.micrometer.core.instrument.MultiGauge.Row;
import io.micrometer.core.instrument.Tags;
import java.util.List;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Counts every control's open findings for the alarm {@code CorebankItgcControlNotEffective} (ADR-0018, ADR-0033): the
 * findings of the audit period that the latest answer still had and nobody accepted. The latest outcome would not do:
 * it stays NOT_EFFECTIVE while a risk is accepted. The numbers come from the database, so every instance has the same
 * and needs no lock. A count that fails takes the gauges away instead of leaving old numbers, and the alarms of the
 * job itself report it.
 */
@Component
class OpenFindingsJob {

    static final String JOB = "itgc-open-findings";
    static final String METER = "corebank.itgc.open.findings";
    static final String CONTROL_TAG = "control";

    private final List<ControlId> controls;
    private final ControlRunQueryService runs;
    private final ScheduledJobMetrics jobMetrics;
    private final MultiGauge openFindings;

    OpenFindingsJob(List<ItgcControl> controls, ControlRunQueryService runs, ScheduledJobMetrics jobMetrics,
                    MeterRegistry meters) {
        this.controls = controls.stream().map(control -> control.definition().id()).toList();
        this.runs = runs;
        this.jobMetrics = jobMetrics;
        this.openFindings = MultiGauge.builder(METER)
                .description("Findings of the audit period that are open and that nobody accepted")
                .register(meters);
        jobMetrics.requireMonitored(JOB);
    }

    @Scheduled(fixedDelayString = "${corebank.itgc.open-findings.interval}",
            initialDelayString = "${corebank.itgc.open-findings.initial-delay}")
    void run() {
        jobMetrics.run(JOB, this::count);
    }

    private void count() {
        List<Row<?>> rows = List.of();
        try {
            rows = rows(runs.countOpenFindings());
        } finally {
            openFindings.register(rows, true);
        }
    }

    /** One for every control, so that a control without a finding says zero and not nothing. */
    private List<Row<?>> rows(Map<ControlId, Long> counts) {
        return controls.stream().<Row<?>>map(control -> Row.of(Tags.of(CONTROL_TAG, control.value()),
                counts.getOrDefault(control, 0L))).toList();
    }
}
