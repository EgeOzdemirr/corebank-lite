package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Population;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Runs a control: the test covers the whole population, the auditor's sample is drawn from it, and the result is kept
 * and announced whatever it is. The verdict is on the audit period: what happened before it is kept apart. Reading the
 * source happens outside the transaction, which would otherwise wait for another system.
 */
@Service
public class RunControlService {

    private final ControlRunRecorder recorder;
    private final SampleSeeds seeds;
    private final SamplingPolicy sampling;
    private final AuditPeriod period;
    private final Clock clock;

    public RunControlService(ControlRunRecorder recorder, SampleSeeds seeds, SamplingPolicy sampling,
                             AuditPeriod period, Clock clock) {
        this.recorder = recorder;
        this.seeds = seeds;
        this.sampling = sampling;
        this.period = period;
        this.clock = clock;
    }

    public ControlRun run(ItgcControl control) {
        Instant startedAt = clock.instant();
        ControlResult result = resultOf(control);
        ControlRun run = new ControlRun(UUID.randomUUID(), control.definition(), Optional.of(period), startedAt,
                clock.instant(), result);
        recorder.record(run);
        return run;
    }

    private ControlResult resultOf(ItgcControl control) {
        Examination examination;
        try {
            examination = control.examine();
        } catch (SourceUnavailableException unavailable) {
            return new ControlResult.SourceUnavailable(unavailable.reason());
        }
        Examination judged = examination.within(period);
        Population population = judged.population();
        return new ControlResult.Concluded(population.size(), population.sha256(),
                Sample.draw(population, seeds.next(), sampling.size()), judged.findings(), judged.acceptedFindings(),
                judged.unavailableTests(), judged.evidence(), examination.before(period));
    }
}
