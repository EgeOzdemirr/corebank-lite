package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TransferReversalJpaRepository extends JpaRepository<TransferReversalJpaEntity, UUID> {

    @Query("select reversal from TransferReversalJpaEntity reversal "
            + "where reversal.requesterUserId = :requester and reversal.idempotencyKey = :key")
    Optional<TransferReversalJpaEntity> findByRequesterAndIdempotencyKey(@Param("requester") String requester,
                                                                         @Param("key") String key);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select reversal from TransferReversalJpaEntity reversal where reversal.id = :id")
    Optional<TransferReversalJpaEntity> findAndLockById(@Param("id") UUID id);

    boolean existsByTransferIdAndStatusIn(UUID transferId, Collection<ReversalStatus> statuses);
}
