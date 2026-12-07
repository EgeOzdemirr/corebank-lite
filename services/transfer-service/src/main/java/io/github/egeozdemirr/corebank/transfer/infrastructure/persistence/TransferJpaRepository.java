package io.github.egeozdemirr.corebank.transfer.infrastructure.persistence;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TransferJpaRepository extends JpaRepository<TransferJpaEntity, UUID> {

    @Query("select transfer from TransferJpaEntity transfer "
            + "where transfer.order.makerUserId = :maker and transfer.idempotencyKey = :key")
    Optional<TransferJpaEntity> findByMakerAndIdempotencyKey(@Param("maker") String maker, @Param("key") String key);

    /** A null status or maker does not restrict; indexes of V12 serve the order with and without a status. */
    @Query("select transfer from TransferJpaEntity transfer "
            + "where (:status is null or transfer.status = :status) "
            + "and (:maker is null or transfer.order.makerUserId = :maker) "
            + "order by transfer.timeline.requestedAt desc, transfer.id desc")
    Page<TransferJpaEntity> findNewestFirst(@Param("status") TransferStatus status, @Param("maker") String maker,
                                            Pageable page);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select transfer from TransferJpaEntity transfer where transfer.id = :id")
    Optional<TransferJpaEntity> findAndLockById(@Param("id") UUID id);
}
