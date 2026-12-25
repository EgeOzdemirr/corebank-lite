package io.github.egeozdemirr.corebank.itgc.application;

import io.github.egeozdemirr.corebank.itgc.domain.control.ControlResult;
import io.github.egeozdemirr.corebank.itgc.domain.control.ControlRun;
import io.github.egeozdemirr.corebank.itgc.domain.control.Examination;
import io.github.egeozdemirr.corebank.itgc.domain.control.Sample;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Runs a control: the test covers the whole population, the auditor's sample is drawn from it, and the result is kept
 * and announced whatever it is. Reading the source happens outside the transaction, which would otherwise wait for
 * another system.
 */
@Service
public class RunControlService {

    private final ControlRunRecorder recorder;
    private final SampleSeeds seeds;
    private final SamplingPolicy sampling;
    private final Clock clock;

    public RunControlService(ControlRunRecorder recorder, SampleSeeds seeds, SamplingPolicy sampling, Clock clock) {
        this.recorder = recorder;
        this.seeds = seeds;
        this.sampling = sampling;
        this.clock = clock;
    }

    public ControlRun run(ItgcControl control) {
        Instant startedAt = clock.instant();
        ControlResult result = resultOf(control);
        ControlRun run = new ControlRun(UUID.randomUUID(), control.definition(), startedAt, clock.instant(), result);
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
        return new ControlResult.Concluded(examination.population().size(), examination.population().sha256(),
                Sample.draw(examination.population(), seeds.next(), sampling.size()), examination.findings(),
                examination.acceptedFindings(), examination.unavailableTests(), examination.evidence());
    }
}
