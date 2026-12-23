package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import java.util.UUID;

/** The key of a pack's encrypted part. It masks itself in a log line. */
public record EvidenceKeyResponse(UUID caseId, String key) {

    static EvidenceKeyResponse from(UUID caseId, EvidenceKey opened) {
        return new EvidenceKeyResponse(caseId, opened.hex());
    }

    @Override
    public String toString() {
        return "EvidenceKeyResponse[caseId=" + caseId + ", key=hidden]";
    }
}
