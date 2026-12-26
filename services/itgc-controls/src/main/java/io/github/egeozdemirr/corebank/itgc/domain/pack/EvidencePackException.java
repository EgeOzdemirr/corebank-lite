package io.github.egeozdemirr.corebank.itgc.domain.pack;

import io.github.egeozdemirr.corebank.itgc.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.itgc.domain.exception.ErrorCategory;
import java.util.UUID;

/** A request about an evidence pack that cannot be answered. */
public final class EvidencePackException extends DomainException {

    private static final long serialVersionUID = 1L;

    private EvidencePackException(ErrorCategory category, String errorCode, String message) {
        super(category, errorCode, message);
    }

    public static EvidencePackException noSuchPack(UUID id) {
        return new EvidencePackException(ErrorCategory.NOT_FOUND, "NOT_FOUND", "evidence pack " + id + " not found");
    }

    /** The pack is there and stays valid; its encrypted file can never be read again. */
    public static EvidencePackException keyNotKept(UUID id) {
        return new EvidencePackException(ErrorCategory.CONFLICT, "EVIDENCE_KEY_NOT_KEPT",
                "the key of evidence pack " + id + " is not kept any more");
    }
}
