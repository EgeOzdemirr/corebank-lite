package io.github.egeozdemirr.corebank.audit.api;

import io.github.egeozdemirr.corebank.audit.domain.verification.ChainBreak;
import io.github.egeozdemirr.corebank.audit.domain.verification.ChainVerification;
import io.swagger.v3.oas.annotations.media.Schema;

/** Result of an audit chain verification; the break fields are null while the chain is valid. */
public record ChainVerificationResponse(
        @Schema(description = "VALID or BROKEN") String status,
        @Schema(description = "Records confirmed from the start of the chain, up to the first break")
        long verifiedRecords,
        @Schema(description = "Sequence number of the first record that does not hold", nullable = true)
        Long firstBrokenSequenceNumber,
        @Schema(description = "SEQUENCE_GAP, PREVIOUS_HASH_MISMATCH, RECORD_HASH_MISMATCH or HEAD_MISMATCH",
                nullable = true)
        String breakReason) {

    static final String VALID = "VALID";
    static final String BROKEN = "BROKEN";

    static ChainVerificationResponse from(ChainVerification verification) {
        return verification.firstBreak()
                .map(chainBreak -> broken(verification.verifiedRecords(), chainBreak))
                .orElseGet(() -> new ChainVerificationResponse(VALID, verification.verifiedRecords(), null, null));
    }

    private static ChainVerificationResponse broken(long verifiedRecords, ChainBreak chainBreak) {
        return new ChainVerificationResponse(BROKEN, verifiedRecords, chainBreak.sequenceNumber(),
                chainBreak.reason().name());
    }
}
