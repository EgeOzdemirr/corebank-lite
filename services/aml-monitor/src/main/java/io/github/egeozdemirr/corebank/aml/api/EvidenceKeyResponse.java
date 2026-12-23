package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import java.util.UUID;

/** The key of one encrypted part of a pack. It masks itself in a log line. */
public record EvidenceKeyResponse(UUID caseId, EvidencePart part, String key) {

    static EvidenceKeyResponse from(UUID caseId, EvidencePart part, EvidenceKey opened) {
        return new EvidenceKeyResponse(caseId, part, opened.hex());
    }

    @Override
    public String toString() {
        return "EvidenceKeyResponse[caseId=" + caseId + ", part=" + part + ", key=hidden]";
    }
}
