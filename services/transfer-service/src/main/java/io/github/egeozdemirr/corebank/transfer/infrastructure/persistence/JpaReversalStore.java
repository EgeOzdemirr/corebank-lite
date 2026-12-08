package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.DuplicateIdempotencyKeyException;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.PageQuery;
import io.github.egeozdemirr.corebank.transfer.application.PageResult;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalListing;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalLocker;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalReader;
import io.github.egeozdemirr.corebank.transfer.application.port.ReversalWriter;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalAlreadyActiveException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ReversalNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.TransferReversal;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.infrastructure.context.RequestContext;
import io.github.egeozdemirr.corebank.transfer.infrastructure.crypto.FieldCipher;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

/** Reversals with the order of the transfer they reverse, read (and decrypted) from the transfer's row. */
@Repository
class JpaReversalStore implements ReversalReader, ReversalListing, ReversalWriter, ReversalLocker {

    /** Unique indexes of V9. */
    private static final String ACTIVE_REVERSAL_INDEX = "transfer_reversal_active_ux";
    private static final String IDEMPOTENCY_KEY_INDEX = "transfer_reversal_requester_idempotency_key_ux";
    private static final List<ReversalStatus> ACTIVE_STATUSES = Arrays.stream(ReversalStatus.values())
            .filter(ReversalStatus::isActive)
            .toList();

    private final TransferReversalJpaRepository repository;
    private final TransferJpaRepository transfers;
    private final RequestContext requestContext;
    private final FieldCipher cipher;

    JpaReversalStore(TransferReversalJpaRepository repository, TransferJpaRepository transfers,
                     RequestContext requestContext, FieldCipher cipher) {
        this.repository = repository;
        this.transfers = transfers;
        this.requestContext = requestContext;
        this.cipher = cipher;
    }

    @Override
    public Optional<TransferReversal> findById(ReversalId reversalId) {
        return repository.findById(reversalId.value()).map(this::toDomain);
    }

    @Override
    public PageResult<TransferReversal> list(Optional<ReversalStatus> status, PageQuery page) {
        Page<TransferReversalJpaEntity> found = repository.findNewestFirst(status.orElse(null),
                PageRequest.of(page.page(), page.size()));
        return new PageResult<>(found.map(this::toDomain).getContent(), page.page(), page.size(),
                found.getTotalElements());
    }

    @Override
    public Optional<TransferReversal> lockById(ReversalId reversalId) {
        return repository.findAndLockById(reversalId.value()).map(this::toDomain);
    }

    @Override
    public Optional<TransferReversal> findByIdempotencyKey(UserId requester, IdempotencyKey idempotencyKey) {
        return repository.findByRequesterAndIdempotencyKey(requester.value(), idempotencyKey.value())
                .map(this::toDomain);
    }

    @Override
    public boolean hasActiveReversal(TransferId transferId) {
        return repository.existsByTransferIdAndStatusIn(transferId.value(), ACTIVE_STATUSES);
    }

    /**
     * Flushed at once, so both unique indexes refuse a duplicate here, inside the caller's transaction. The request's
     * correlation id is stored with the reversal, so later system events about it can carry the same id.
     */
    @Override
    public void add(TransferReversal reversal, IdempotencyKey idempotencyKey) {
        try {
            repository.saveAndFlush(TransferReversalJpaEntity.newFrom(reversal, idempotencyKey,
                    requestContext.correlationId()));
        } catch (DataIntegrityViolationException violation) {
            String index = violatedConstraint(violation);
            if (IDEMPOTENCY_KEY_INDEX.equals(index)) {
                throw new DuplicateIdempotencyKeyException(violation);
            }
            if (ACTIVE_REVERSAL_INDEX.equals(index)) {
                throw new ReversalAlreadyActiveException(reversal.transferId(), violation);
            }
            throw violation;
        }
    }

    /** Changes the managed entity; Hibernate issues {@code UPDATE ... WHERE version = ?} at flush. */
    @Override
    public void update(TransferReversal reversal) {
        TransferReversalJpaEntity entity = repository.findById(reversal.id().value())
                .orElseThrow(() -> new ReversalNotFoundException(reversal.id()));
        entity.applyChangesFrom(reversal);
    }

    private TransferReversal toDomain(TransferReversalJpaEntity entity) {
        TransferId transferId = new TransferId(entity.transferId());
        TransferJpaEntity transfer = transfers.findById(transferId.value())
                .orElseThrow(() -> new TransferNotFoundException(transferId));
        return entity.toDomain(transfer.toDomain(cipher).snapshot());
    }

    private static String violatedConstraint(DataIntegrityViolationException violation) {
        return violation.getCause() instanceof ConstraintViolationException constraint
                ? constraint.getConstraintName()
                : null;
    }
}
