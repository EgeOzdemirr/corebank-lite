package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.domain.subject.IndexGeneration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Keeps an index by subject that was built with the rules and the key the service has now (ADR-0039). If there is one,
 * there is nothing to do; otherwise a new generation is filled from the chain and takes over once it is complete.
 */
@Service
public class BuildSubjectIndexService {

    private static final Logger LOG = LoggerFactory.getLogger(BuildSubjectIndexService.class);

    private final IndexGenerationRecorder generations;
    private final SubjectIndexFillStep fillStep;

    public BuildSubjectIndexService(IndexGenerationRecorder generations, SubjectIndexFillStep fillStep) {
        this.generations = generations;
        this.fillStep = fillStep;
    }

    public void build() {
        IndexGeneration generation = generations.currentOrStarted();
        if (!generation.active()) {
            finish(generation);
        }
        generations.removeRetired();
    }

    private void finish(IndexGeneration started) {
        LOG.info("Building the audit trail's subject index: generation={}, reason={}, records {} to {}",
                started.number(), started.reason(), started.filledUpTo() + 1, started.backfillUpTo());
        IndexGeneration generation = started;
        while (!generation.isFilled()) {
            generation = fillStep.fillNextPage(generation);
        }
        SubjectIndexBuild build = generations.activate(generation);
        LOG.info("The audit trail's subject index was built: generation={}, reason={}, unindexedRecords={}, "
                        + "difference={}", generation.number(), generation.reason(), build.unindexedRecords(),
                build.difference().map(Object::toString).orElse("not comparable"));
    }
}
