package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import com.google.protobuf.Timestamp;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntries;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountInformationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetAccountBalanceRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ListAccountEntriesRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.MonetaryAmount;
import io.github.egeozdemirr.corebank.openbanking.application.AccountBalance;
import io.github.egeozdemirr.corebank.openbanking.application.AccountDirectoryUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.AccountEntry;
import io.github.egeozdemirr.corebank.openbanking.application.Amount;
import io.github.egeozdemirr.corebank.openbanking.application.EntryDirection;
import io.github.egeozdemirr.corebank.openbanking.application.EntryPage;
import io.github.egeozdemirr.corebank.openbanking.application.PageRequest;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountInformation;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Reads balances and ledger lines from account-service's {@code AccountInformationService} (ADR-0026), with the
 * lookup-only token. NOT_FOUND means no such customer account; any other failure means account-service could not
 * answer, and the ERROR line names only the call and the status code, never an amount.
 */
@Component
class GrpcAccountInformation implements AccountInformation {

    private static final Logger LOG = LoggerFactory.getLogger(GrpcAccountInformation.class);

    private final AccountInformationServiceGrpc.AccountInformationServiceBlockingStub accountService;
    private final AccountServiceProperties properties;

    GrpcAccountInformation(AccountInformationServiceGrpc.AccountInformationServiceBlockingStub accountService,
                           AccountServiceProperties properties) {
        this.accountService = accountService;
        this.properties = properties;
    }

    @Override
    public Optional<AccountBalance> balanceOf(AccountId account) {
        return call("balance", () -> new AccountBalance(account, amount(withDeadline()
                .getAccountBalance(GetAccountBalanceRequest.newBuilder().setAccountId(account.value().toString())
                        .build())
                .getBalance())));
    }

    @Override
    public Optional<EntryPage> entriesOf(AccountId account, PageRequest page) {
        return call("entries", () -> page(withDeadline().listAccountEntries(ListAccountEntriesRequest.newBuilder()
                .setAccountId(account.value().toString()).setPage(page.page()).setSize(page.size()).build())));
    }

    private AccountInformationServiceGrpc.AccountInformationServiceBlockingStub withDeadline() {
        return accountService.withDeadlineAfter(properties.callDeadline().toMillis(), TimeUnit.MILLISECONDS);
    }

    private static <T> Optional<T> call(String name, Supplier<T> call) {
        try {
            return Optional.of(call.get());
        } catch (StatusRuntimeException failure) {
            if (failure.getStatus().getCode() == Status.Code.NOT_FOUND) {
                return Optional.empty();
            }
            LOG.error("Account information read failed: call={}, status={}", name, failure.getStatus().getCode());
            throw new AccountDirectoryUnavailableException(failure);
        }
    }

    private static EntryPage page(AccountEntries entries) {
        return new EntryPage(entries.getEntriesList().stream().map(entry -> new AccountEntry(
                        UUID.fromString(entry.getEntryId()), UUID.fromString(entry.getPostingId()),
                        entry.getPostingType(), EntryDirection.valueOf(entry.getDirection()),
                        amount(entry.getAmount()), instant(entry.getPostedAt()))).toList(),
                entries.getPage(), entries.getSize(), entries.getTotalEntries());
    }

    private static Amount amount(MonetaryAmount amount) {
        return new Amount(new BigDecimal(amount.getAmount()), Currency.getInstance(amount.getCurrency()));
    }

    private static Instant instant(Timestamp timestamp) {
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }
}
