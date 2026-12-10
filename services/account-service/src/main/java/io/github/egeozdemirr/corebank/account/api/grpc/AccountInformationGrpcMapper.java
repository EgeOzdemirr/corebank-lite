package io.github.egeozdemirr.corebank.account.api.grpc;

import io.github.egeozdemirr.corebank.account.application.AccountBalance;
import io.github.egeozdemirr.corebank.account.application.PageQuery;
import io.github.egeozdemirr.corebank.account.application.PageResult;
import io.github.egeozdemirr.corebank.account.domain.ledger.LedgerEntry;
import io.github.egeozdemirr.corebank.account.domain.money.Money;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntries;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntry;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ListAccountEntriesRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.MonetaryAmount;

/** Messages of {@code AccountInformationService}: only ids, amounts and times, never an IBAN, name or TCKN. */
final class AccountInformationGrpcMapper {

    /** The same limit as the HTTP API's pages. */
    static final int MAX_PAGE_SIZE = 100;

    private AccountInformationGrpcMapper() {
    }

    static PageQuery pageQuery(ListAccountEntriesRequest request) {
        if (request.getPage() < 0 || request.getSize() < 1 || request.getSize() > MAX_PAGE_SIZE) {
            throw new InvalidGrpcRequestException("page must be 0 or more and size between 1 and " + MAX_PAGE_SIZE);
        }
        return new PageQuery(request.getPage(), request.getSize());
    }

    static io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountBalance toMessage(AccountBalance balance) {
        return io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountBalance.newBuilder()
                .setAccountId(balance.accountId().value().toString())
                .setBalance(amount(balance.balance()))
                .build();
    }

    static AccountEntries toMessage(PageResult<LedgerEntry> entries) {
        return AccountEntries.newBuilder()
                .addAllEntries(entries.items().stream().map(AccountInformationGrpcMapper::toMessage).toList())
                .setPage(entries.page())
                .setSize(entries.size())
                .setTotalEntries(entries.totalItems())
                .build();
    }

    private static AccountEntry toMessage(LedgerEntry entry) {
        return AccountEntry.newBuilder()
                .setEntryId(entry.id().value().toString())
                .setPostingId(entry.postingId().value().toString())
                .setPostingType(entry.postingType().name())
                .setDirection(entry.direction().name())
                .setAmount(amount(entry.amount()))
                .setPostedAt(LedgerGrpcMapper.timestamp(entry.postedAt()))
                .build();
    }

    private static MonetaryAmount amount(Money money) {
        return MonetaryAmount.newBuilder()
                .setAmount(money.amount().toPlainString())
                .setCurrency(money.currency().getCurrencyCode())
                .build();
    }
}
