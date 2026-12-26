package io.github.egeozdemirr.corebank.itgc.api;

import java.util.UUID;

/** A pack's key; it opens that pack's encrypted file and nothing else. */
record EvidenceKeyResponse(UUID packId, String key) {

    /** The key must not reach a log through a generated toString. */
    @Override
    public String toString() {
        return "EvidenceKeyResponse[packId=" + packId + ", key hidden]";
    }
}
