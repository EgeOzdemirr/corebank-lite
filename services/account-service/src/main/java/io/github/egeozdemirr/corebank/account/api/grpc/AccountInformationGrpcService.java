package io.github.egeozdemirr.corebank.account.api.grpc;

import io.github.egeozdemirr.corebank.account.application.AccountQueryService;
import io.github.egeozdemirr.corebank.account.application.LedgerQueryService;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountBalance;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntries;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountInformationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetAccountBalanceRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ListAccountEntriesRequest;
import io.grpc.stub.StreamObserver;
import org.springframework.grpc.server.service.GrpcService;

/**
 * The read-only API for open-banking-service's account information (ADR-0026), gRPC translation only. Customer
 * accounts only; who owns the account, the caller checks with {@code GetCustomerAccount} before it reads.
 */
@GrpcService
public class AccountInformationGrpcService extends AccountInformationServiceGrpc.AccountInformationServiceImplBase {

    private final AccountQueryService accountQueryService;
    private final LedgerQueryService ledgerQueryService;

    public AccountInformationGrpcService(AccountQueryService accountQueryService,
                                         LedgerQueryService ledgerQueryService) {
        this.accountQueryService = accountQueryService;
        this.ledgerQueryService = ledgerQueryService;
    }

    @Override
    public void getAccountBalance(GetAccountBalanceRequest request, StreamObserver<AccountBalance> response) {
        complete(response, AccountInformationGrpcMapper.toMessage(accountQueryService.getCustomerAccountBalance(
                LedgerGrpcMapper.accountId(request.getAccountId(), "account_id"))));
    }

    @Override
    public void listAccountEntries(ListAccountEntriesRequest request, StreamObserver<AccountEntries> response) {
        complete(response, AccountInformationGrpcMapper.toMessage(ledgerQueryService.getCustomerAccountEntries(
                LedgerGrpcMapper.accountId(request.getAccountId(), "account_id"),
                AccountInformationGrpcMapper.pageQuery(request))));
    }

    private static <T> void complete(StreamObserver<T> response, T message) {
        response.onNext(message);
        response.onCompleted();
    }
}
