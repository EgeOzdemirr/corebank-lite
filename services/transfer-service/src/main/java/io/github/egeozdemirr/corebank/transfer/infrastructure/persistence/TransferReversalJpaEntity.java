package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalReason;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalRejection;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalSnapshot;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalTimeline;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferSnapshot;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * The reversal's own state. The order it reverses (accounts, IBANs, beneficiary, amount) and the transfer's checker
 * are not copied: they are read from the transfer's row, where the personal data is encrypted (ADR-0014).
 */
@Entity
@Table(name = "transfer_reversal")
class TransferReversalJpaEntity {

    @Id
    private UUID id;

    @Column(name = "transfer_id", nullable = false, updatable = false)
    private UUID transferId;

    @Enumerated(EnumType.STRING)
    @Column(name = "reason_code", nullable = false, updatable = false, length = 32)
    private ReversalReason reasonCode;

    @Column(name = "requester_user_id", nullable = false, updatable = false, length = 64)
    private String requesterUserId;

    @Column(name = "idempotency_key", nullable = false, updatable = false, length = 64)
    private String idempotencyKey;

    /** Of the request; the reversal's later system events reuse it (ADR-0008). */
    @Column(name = "correlation_id", nullable = false, updatable = false, length = 64)
    private String correlationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private ReversalStatus status;

    @Column(name = "checker_user_id", length = 64)
    private String checkerUserId;

    @Column(name = "rejection_code", length = 64)
    private String rejectionCode;

    @Column(name = "requested_at", nullable = false, updatable = false)
    private Instant requestedAt;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "posted_at")
    private Instant postedAt;

    @Column(name = "rejected_at")
    private Instant rejectedAt;

    /** Optimistic lock: a second writer that did not take the row lock fails instead of overwriting a decision. */
    @Version
    private Long version;

    protected TransferReversalJpaEntity() {
        // required by JPA
    }

    static TransferReversalJpaEntity newFrom(TransferReversal reversal, IdempotencyKey idempotencyKey,
                                             String correlationId) {
        ReversalSnapshot state = reversal.snapshot();
        TransferReversalJpaEntity entity = new TransferReversalJpaEntity();
        entity.id = state.id().value();
        entity.transferId = state.transferId().value();
        entity.reasonCode = state.reason();
        entity.requesterUserId = state.requester().value();
        entity.idempotencyKey = idempotencyKey.value();
        entity.correlationId = correlationId;
        entity.requestedAt = state.timeline().requestedAt();
        entity.applyChangesFrom(reversal);
        return entity;
    }

    /** Copies what a reversal may change after it was requested. */
    void applyChangesFrom(TransferReversal reversal) {
        ReversalSnapshot state = reversal.snapshot();
        status = state.status();
        checkerUserId = Optional.ofNullable(state.checker()).map(UserId::value).orElse(null);
        rejectionCode = Optional.ofNullable(state.rejection()).map(ReversalRejection::code).orElse(null);
        approvedAt = state.timeline().approved().orElse(null);
        postedAt = state.timeline().posted().orElse(null);
        rejectedAt = state.timeline().rejected().orElse(null);
    }

    /** {@code transfer}: the reversed transfer, whose order and checker the reversal carries in its events. */
    TransferReversal toDomain(TransferSnapshot transfer) {
        return TransferReversal.restore(new ReversalSnapshot(new ReversalId(id), transfer.id(), transfer.order(),
                transfer.checker(), reasonCode, new UserId(requesterUserId), status,
                Optional.ofNullable(checkerUserId).map(UserId::new).orElse(null),
                new ReversalTimeline(requestedAt, approvedAt, postedAt, rejectedAt),
                Optional.ofNullable(rejectionCode).map(ReversalRejection::new).orElse(null)));
    }

    UUID transferId() {
        return transferId;
    }
}
