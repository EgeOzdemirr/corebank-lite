package io.github.egeozdemirr.corebank.aml.domain.evidence;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import java.util.Objects;

/**
 * The evidence of a closed case as one ZIP file, fixed at its closure (ADR-0034). The manifest inside names every other
 * file with its digest, so the manifest's own digest, which the audit trail keeps, stands for the whole pack.
 */
public final class EvidencePack {

    private final CaseId caseId;
    private final int caseVersion;
    private final AccountId account;
    private final StaffAction approval;
    private final Sha256Digest manifestDigest;
    private final byte[] content;

    public EvidencePack(CaseId caseId, int caseVersion, AccountId account, StaffAction approval,
                         Sha256Digest manifestDigest, byte[] content) {
        this.caseId = Objects.requireNonNull(caseId, "caseId");
        this.caseVersion = caseVersion;
        this.account = Objects.requireNonNull(account, "account");
        this.approval = Objects.requireNonNull(approval, "approval");
        this.manifestDigest = Objects.requireNonNull(manifestDigest, "manifestDigest");
        this.content = content.clone();
        if (content.length == 0) {
            throw new IllegalArgumentException("an evidence pack is not empty");
        }
    }

    public CaseId caseId() {
        return caseId;
    }

    public int caseVersion() {
        return caseVersion;
    }

    /** The account of the alert the case was opened with, by which the case's events are keyed. */
    public AccountId account() {
        return account;
    }

    /** Who closed the case, and when: the pack is made in that moment. */
    public StaffAction approval() {
        return approval;
    }

    public Sha256Digest manifestDigest() {
        return manifestDigest;
    }

    public byte[] content() {
        return content.clone();
    }
}
