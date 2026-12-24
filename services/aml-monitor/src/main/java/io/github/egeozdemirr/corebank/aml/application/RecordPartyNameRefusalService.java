package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.casework.PartyNameRefusal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Records a refused note in a transaction of its own (ADR-0034): the refusal undoes the writer's transaction, and the
 * record must not go with it. If it cannot be stored, the writer gets an error instead of the refusal.
 */
@Service
public class RecordPartyNameRefusalService {

    private final PartyNameRefusals refusals;
    private final PartyNameRefusalWatch watch;

    public RecordPartyNameRefusalService(PartyNameRefusals refusals, PartyNameRefusalWatch watch) {
        this.refusals = refusals;
        this.watch = watch;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(PartyNameRefusal refusal) {
        refusals.refused(refusal);
        watch.noticed(refusal);
    }
}
