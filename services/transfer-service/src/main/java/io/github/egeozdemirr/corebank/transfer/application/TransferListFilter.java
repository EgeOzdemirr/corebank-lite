package io.github.egeozdemirr.corebank.transfer.application;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferStatus;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Optional;

/**
 * Which transfers to list.
 *
 * @param status only transfers in this status; {@code null} for every status
 * @param maker  only transfers this user made; {@code null} for every maker
 */
public record TransferListFilter(TransferStatus status, UserId maker) {

    public Optional<TransferStatus> statusIfRestricted() {
        return Optional.ofNullable(status);
    }

    public Optional<UserId> makerIfRestricted() {
        return Optional.ofNullable(maker);
    }
}
