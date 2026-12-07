package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TransferReversalJpaRepository extends JpaRepository<TransferReversalJpaEntity, UUID> {

    @Query("select reversal from TransferReversalJpaEntity reversal "
            + "where reversal.requesterUserId = :requester and reversal.idempotencyKey = :key")
    Optional<TransferReversalJpaEntity> findByRequesterAndIdempotencyKey(@Param("requester") String requester,
                                                                         @Param("key") String key);

    /** A null status does not restrict; indexes of V12 serve the order with and without a status. */
    @Query("select reversal from TransferReversalJpaEntity reversal "
            + "where (:status is null or reversal.status = :status) "
            + "order by reversal.requestedAt desc, reversal.id desc")
    Page<TransferReversalJpaEntity> findNewestFirst(@Param("status") ReversalStatus status, Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select reversal from TransferReversalJpaEntity reversal where reversal.id = :id")
    Optional<TransferReversalJpaEntity> findAndLockById(@Param("id") UUID id);

    boolean existsByTransferIdAndStatusIn(UUID transferId, Collection<ReversalStatus> statuses);
}
