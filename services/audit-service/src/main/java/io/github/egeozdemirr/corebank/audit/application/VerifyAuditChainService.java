package io.github.egeozdemirr.corebank.audit.application;

import io.github.egeozdemirr.corebank.audit.application.port.AuditTrailReader;
import io.github.egeozdemirr.corebank.audit.domain.trail.AuditRecord;
import io.github.egeozdemirr.corebank.audit.domain.trail.ChainHead;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerifier;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Walks the whole audit chain from the first record and reports the first break (ADR-0011).
 *
 * <p>The head and every page are read in one repeatable-read snapshot, so records appended meanwhile cannot make a
 * sound chain look broken. Records are read a page at a time; the walk stops at the first break.
 */
public class VerifyAuditChainService {

    private static final Logger LOG = LoggerFactory.getLogger(VerifyAuditChainService.class);

    private final AuditTrailReader trailReader;
    private final int pageSize;

    /** {@code pageSize} is positive; the configuration checks it at startup. */
    public VerifyAuditChainService(AuditTrailReader trailReader, int pageSize) {
        this.trailReader = trailReader;
        this.pageSize = pageSize;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ChainVerification verify() {
        ChainHead storedHead = trailReader.readHead();
        ChainVerifier verifier = new ChainVerifier();
        walk(verifier);
        ChainVerification verification = verifier.finish(storedHead);
        if (verification.isValid()) {
            LOG.info("Audit chain verified: {}", verification);
        } else {
            LOG.error("Audit chain is broken: {}", verification);
        }
        return verification;
    }

    private void walk(ChainVerifier verifier) {
        long lastRead = 0;
        List<AuditRecord> page;
        do {
            page = trailReader.readAfter(lastRead, pageSize);
            for (AuditRecord record : page) {
                if (!verifier.accept(record)) {
                    return;
                }
                lastRead = record.sequenceNumber();
            }
        } while (!page.isEmpty() && page.size() == pageSize);
    }
}
