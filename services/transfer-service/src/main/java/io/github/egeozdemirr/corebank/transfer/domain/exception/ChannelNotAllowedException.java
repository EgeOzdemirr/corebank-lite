package io.github.egeozdemirr.corebank.transfer.domain.exception;

import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import java.io.Serial;

/**
 * The channel is not the caller's to choose: {@code OPEN_BANKING} is set only for a payment a third party initiated
 * and the customer authorised (ADR-0026), so that transaction monitoring can rely on it.
 */
public final class ChannelNotAllowedException extends DomainException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ChannelNotAllowedException(TransferChannel channel) {
        super(ErrorCategory.INVALID_INPUT, "CHANNEL_NOT_ALLOWED", "The channel " + channel + " is not allowed here");
    }
}
