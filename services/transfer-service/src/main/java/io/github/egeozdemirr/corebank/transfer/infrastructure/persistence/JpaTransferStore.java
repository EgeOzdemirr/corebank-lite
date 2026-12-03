package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.application.DuplicateIdempotencyKeyException;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferLocker;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferReader;
import io.github.egeozdemirr.corebank.transfer.application.port.TransferWriter;
import io.github.egeozdemirr.corebank.transfer.domain.exception.TransferNotFoundException;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.time.LocalDate;
import java.util.Optional;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Repository;

@Repository
class JpaTransferStore implements TransferReader, TransferWriter, TransferLocker {

    /** Unique index of V2: one transfer per maker and idempotency key. */
    private static final String IDEMPOTENCY_KEY_INDEX = "transfer_maker_idempotency_key_ux";

    private final TransferJpaRepository repository;

    JpaTransferStore(TransferJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<Transfer> findById(TransferId transferId) {
        return repository.findById(transferId.value()).map(TransferJpaEntity::toDomain);
    }

    @Override
    public Optional<Transfer> lockById(TransferId transferId) {
        return repository.findAndLockById(transferId.value()).map(TransferJpaEntity::toDomain);
    }

    @Override
    public Optional<Transfer> findByIdempotencyKey(UserId maker, IdempotencyKey idempotencyKey) {
        return repository.findByMakerAndIdempotencyKey(maker.value(), idempotencyKey.value())
                .map(TransferJpaEntity::toDomain);
    }

    /**
     * Flushed at once, so that the daily usage release (JDBC, by id) can see the row and a duplicate idempotency key
     * is refused here, inside the caller's transaction, where it rolls the reservation back too.
     */
    @Override
    public void add(Transfer transfer, LocalDate businessDay, IdempotencyKey idempotencyKey) {
        try {
            repository.saveAndFlush(TransferJpaEntity.newFrom(transfer, businessDay, idempotencyKey));
        } catch (DataIntegrityViolationException violation) {
            if (isDuplicateIdempotencyKey(violation)) {
                throw new DuplicateIdempotencyKeyException(violation);
            }
            throw violation;
        }
    }

    private static boolean isDuplicateIdempotencyKey(DataIntegrityViolationException violation) {
        return violation.getCause() instanceof ConstraintViolationException constraint
                && IDEMPOTENCY_KEY_INDEX.equals(constraint.getConstraintName());
    }

    /** Changes the managed entity; Hibernate issues {@code UPDATE ... WHERE version = ?} at flush. */
    @Override
    public void update(Transfer transfer) {
        TransferJpaEntity entity = repository.findById(transfer.id().value())
                .orElseThrow(() -> new TransferNotFoundException(transfer.id()));
        entity.applyChangesFrom(transfer);
    }
}
