package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.IndexGenerations;
import io.github.egeozdemirr.corebank.audit.domain.subject.IndexRequirements;
import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectIndexVerification;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checks the index that answers searches against the chain (ADR-0039). It repairs nothing: what is missing is evidence.
 * Unlike the check of the chain itself (ADR-0011) this one needs the keys, because what a record is about is encrypted.
 */
@Service
public class VerifySubjectIndexService {

    private static final Logger LOG = LoggerFactory.getLogger(VerifySubjectIndexService.class);

    private final IndexGenerations generations;
    private final IndexRequirements requirements;
    private final SubjectIndexComparisonStep comparison;

    public VerifySubjectIndexService(IndexGenerations generations, IndexRequirements requirements,
                                     SubjectIndexComparisonStep comparison) {
        this.generations = generations;
        this.requirements = requirements;
        this.comparison = comparison;
    }

    /** Empty while there is no index with the service's key and rules, that is until its first build is complete. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Optional<SubjectIndexVerification> verify() {
        Optional<SubjectIndexVerification> verification = generations.active().filter(requirements::canCheck)
                .map(comparison::compare);
        verification.ifPresentOrElse(VerifySubjectIndexService::log,
                () -> LOG.warn("The audit trail's subject index is not built yet, so there is nothing to check"));
        return verification;
    }

    private static void log(SubjectIndexVerification verification) {
        if (verification.indexMatches() && verification.unreadable().count() == 0) {
            LOG.info("The audit trail's subject index matches the chain: {}", verification);
        } else {
            LOG.error("The audit trail's subject index does not match the chain, or messages cannot be read: {}",
                    verification);
        }
    }
}
