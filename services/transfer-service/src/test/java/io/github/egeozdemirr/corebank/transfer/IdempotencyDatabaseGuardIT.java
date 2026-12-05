package io.github.egeozdemirr.corebank.transfer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.application.CreateTransferCommand;
import io.github.egeozdemirr.corebank.transfer.application.CreateTransferService;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKey;
import io.github.egeozdemirr.corebank.transfer.application.IdempotencyKeyAlreadyUsedException;
import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.identity.Iban;
import io.github.egeozdemirr.corebank.transfer.domain.money.Money;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.BeneficiaryName;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.Transfer;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferChannel;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * The database's guard on its own: the service is called directly, so no idempotency store is involved, as if Redis
 * had been bypassed (store outage, expired lease, a bug). A key still creates exactly one transfer (ADR-0006).
 */
class IdempotencyDatabaseGuardIT extends TransferApiIntegrationTest {

    @Autowired
    private CreateTransferService createTransferService;

    @Test
    void secondTransferWithTheSameMakerAndKey_isRefusedAndLeavesNoTrace() {
        IdempotencyKey key = TestTransfers.newKey();
        Transfer first = createTransferService.create(command(MAKER, key));
        long outboxAfterFirst = outboxEventCount();

        assertThatThrownBy(() -> createTransferService.create(command(MAKER, key)))
                .isInstanceOfSatisfying(IdempotencyKeyAlreadyUsedException.class,
                        refused -> assertThat(refused.existingTransfer()).isEqualTo(first.id()));

        assertThat(transfersOfSource()).isOne();
        assertThat(reservedToday()).isEqualByComparingTo("100.00");
        assertThat(outboxEventCount()).isEqualTo(outboxAfterFirst);
        assertThat(accountService.postingRequests()).hasSize(1);
        assertThat(jdbcClient.sql("SELECT idempotency_key FROM transfer WHERE id = :id")
                .param("id", first.id().value()).query(String.class).single()).isEqualTo(key.value());
    }

    @Test
    void theSameKeyFromAnotherMaker_isAnotherTransfer() {
        IdempotencyKey key = TestTransfers.newKey();
        createTransferService.create(command(MAKER, key));

        createTransferService.create(command("maker-2", key));

        assertThat(transfersOfSource()).isEqualTo(2);
    }

    private CreateTransferCommand command(String maker, IdempotencyKey key) {
        return new CreateTransferCommand(new AccountId(UUID.fromString(sourceAccountId)), new Iban(targetIban),
                new BeneficiaryName("Mehmet Demir"), Money.of("100.00", TestTransfers.TRY), TransferChannel.API,
                new UserId(maker), TestTransfers.CUSTOMER, key);
    }

    private long outboxEventCount() {
        return jdbcClient.sql("SELECT COUNT(*) FROM outbox_event").query(Long.class).single();
    }
}
