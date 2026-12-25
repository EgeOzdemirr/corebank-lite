package io.github.egeozdemirr.corebank.itgc.api;

import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The evidence packs made so far, without their content. */
record EvidencePackListResponse(List<Pack> packs) {

    static EvidencePackListResponse from(List<PackSummary> packs) {
        return new EvidencePackListResponse(packs.stream().map(Pack::from).toList());
    }

    /** {@code createdAt} is also the moment up to which the pack covers the period. */
    record Pack(UUID id, int auditPeriodVersion, Instant coversFrom, String createdBy, Instant createdAt,
                String manifestSha256) {

        static Pack from(PackSummary pack) {
            return new Pack(pack.id(), pack.periodVersion(), pack.coversFrom(), pack.createdBy(), pack.createdAt(),
                    pack.manifestSha256());
        }
    }
}
