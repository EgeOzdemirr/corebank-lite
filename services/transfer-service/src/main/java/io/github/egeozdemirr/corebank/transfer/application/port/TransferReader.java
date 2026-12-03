package io.github.egeozdemirr.corebank.transfer.application.port;

import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Optional;

public interface TransferReader {

    Optional<Transfer> findById(TransferId transferId);

    Optional<Transfer> findByIdempotencyKey(UserId maker, IdempotencyKey idempotencyKey);
}
