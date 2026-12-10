package io.github.egeozdemirr.corebank.transfer.infrastructure.outbox;

import io.github.egeozdemirr.corebank.contracts.events.common.MonetaryAmountV1;
import io.github.egeozdemirr.corebank.contracts.events.common.TransferDetailsV1;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.InitiatingClient;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Optional;

/** The fields every transfer and reversal event shares, as the monitoring rules need them (ADR-0001, ADR-0016). */
final class TransferDetailsFields {

    private TransferDetailsFields() {
    }

    static <T extends TransferDetailsV1> T fill(T payload, TransferId transferId, TransferOrder order,
                                                Optional<UserId> checker) {
        payload.setTransferId(transferId.value());
        payload.setSourceAccountId(order.source().accountId().value());
        payload.setSourceIban(order.source().iban().value());
        payload.setTargetAccountId(order.target().accountId().value());
        payload.setTargetIban(order.target().iban().value());
        payload.setBeneficiaryName(order.beneficiaryName().value());
        payload.setAmount(new MonetaryAmountV1()
                .withAmount(order.amount().amount().toPlainString())
                .withCurrency(order.amount().currency().getCurrencyCode()));
        payload.setChannel(TransferDetailsV1.Channel.valueOf(order.channel().name()));
        payload.setMakerUserId(order.maker().value());
        payload.setCheckerUserId(checker.map(UserId::value).orElse(null));
        payload.setInitiatingClientId(order.initiatingClient().map(InitiatingClient::clientId).orElse(null));
        return payload;
    }
}
