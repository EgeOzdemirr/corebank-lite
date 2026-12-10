package io.github.egeozdemirr.corebank.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.rpc.ErrorInfo;
import io.github.egeozdemirr.corebank.account.application.OpenAccountCommand;
import io.github.egeozdemirr.corebank.account.application.OpenAccountService;
import io.github.egeozdemirr.corebank.account.domain.account.Account;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.account.domain.account.HolderName;
import io.github.egeozdemirr.corebank.account.domain.identity.Tckn;
import io.github.egeozdemirr.corebank.account.infrastructure.context.AuthenticatedActorExtension;
import io.github.egeozdemirr.corebank.account.support.PostgresContainerConfiguration;
import io.github.egeozdemirr.corebank.account.support.SyntheticData;
import io.github.egeozdemirr.corebank.account.support.TestAccounts;
import io.github.egeozdemirr.corebank.account.support.TestTokenConfiguration;
import io.github.egeozdemirr.corebank.account.support.TestTokens;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountBalance;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntries;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntry;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountInformationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetAccountBalanceRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ListAccountEntriesRequest;
import io.grpc.ClientInterceptor;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.StatusProto;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.grpc.test.autoconfigure.AutoConfigureTestGrpcTransport;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.grpc.client.GlobalClientInterceptor;
import org.springframework.grpc.client.ImportGrpcClients;
import org.springframework.grpc.client.interceptor.security.BearerTokenAuthenticationInterceptor;

/**
 * The read-only API for open-banking-service (ADR-0026) end to end: generated stub with open-banking-service's
 * ACCOUNT_LOOKUP token, in-process transport, service layer and PostgreSQL.
 */
@SpringBootTest
@ExtendWith(AuthenticatedActorExtension.class)
@AutoConfigureTestGrpcTransport
@ImportGrpcClients(types = AccountInformationServiceGrpc.AccountInformationServiceBlockingStub.class)
@Import({PostgresContainerConfiguration.class, TestTokenConfiguration.class,
    AccountInformationGrpcServiceIT.OpenBankingServiceToken.class})
class AccountInformationGrpcServiceIT {

    private static final String TRY_FUNDING_ACCOUNT = "00000000-0000-4000-8000-000000000001";

    @Autowired
    private AccountInformationServiceGrpc.AccountInformationServiceBlockingStub information;

    @Autowired
    private OpenAccountService openAccountService;

    @Test
    void balance_isTheLedgersBalanceAndNothingElse() {
        Account account = open("250.00");

        AccountBalance balance = information.getAccountBalance(balanceRequest(account.id().toString()));

        assertThat(balance.getAccountId()).isEqualTo(account.id().toString());
        assertThat(balance.getBalance().getAmount()).isEqualTo("250.00");
        assertThat(balance.getBalance().getCurrency()).isEqualTo("TRY");
        assertThat(balance.toString()).doesNotContain(account.iban().value());
    }

    @Test
    void entries_areTheAccountsLedgerLines() {
        Account account = open("75.00");

        AccountEntries entries = information.listAccountEntries(entriesRequest(account.id().toString(), 0, 10));

        assertThat(entries.getTotalEntries()).isOne();
        assertThat(entries.getPage()).isZero();
        assertThat(entries.getSize()).isEqualTo(10);
        AccountEntry opening = entries.getEntries(0);
        assertThat(opening.getPostingType()).isEqualTo("OPENING_DEPOSIT");
        assertThat(opening.getDirection()).isEqualTo("CREDIT");
        assertThat(opening.getAmount().getAmount()).isEqualTo("75.00");
        assertThat(opening.getPostedAt().getSeconds()).isPositive();
    }

    @Test
    void fundingOrUnknownAccount_isNotFound() {
        assertRejected(() -> information.getAccountBalance(balanceRequest(TRY_FUNDING_ACCOUNT)),
                Status.Code.NOT_FOUND, "ACCOUNT_NOT_FOUND");
        assertRejected(() -> information.listAccountEntries(entriesRequest(TRY_FUNDING_ACCOUNT, 0, 10)),
                Status.Code.NOT_FOUND, "ACCOUNT_NOT_FOUND");
    }

    @Test
    void malformedRequests_areInvalidArguments() {
        String accountId = open("1.00").id().toString();

        assertRejected(() -> information.getAccountBalance(balanceRequest("not-a-uuid")),
                Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
        assertRejected(() -> information.listAccountEntries(entriesRequest(accountId, -1, 10)),
                Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
        assertRejected(() -> information.listAccountEntries(entriesRequest(accountId, 0, 0)),
                Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
        assertRejected(() -> information.listAccountEntries(entriesRequest(accountId, 0, 101)),
                Status.Code.INVALID_ARGUMENT, "INVALID_REQUEST");
    }

    private Account open(String deposit) {
        return openAccountService.open(new OpenAccountCommand(CustomerId.newId(),
                new HolderName(SyntheticData.fullName()), new Tckn(SyntheticData.tckn()), TestAccounts.TRY,
                TestAccounts.money(deposit)));
    }

    private static GetAccountBalanceRequest balanceRequest(String accountId) {
        return GetAccountBalanceRequest.newBuilder().setAccountId(accountId).build();
    }

    private static ListAccountEntriesRequest entriesRequest(String accountId, int page, int size) {
        return ListAccountEntriesRequest.newBuilder().setAccountId(accountId).setPage(page).setSize(size).build();
    }

    private static void assertRejected(ThrowingCallable call, Status.Code code, String errorCode) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(StatusRuntimeException.class, rejection -> {
                    assertThat(rejection.getStatus().getCode()).isEqualTo(code);
                    assertThat(errorInfo(rejection).getReason()).isEqualTo(errorCode);
                });
    }

    private static ErrorInfo errorInfo(StatusRuntimeException rejection) {
        try {
            return StatusProto.fromThrowable(rejection).getDetails(0).unpack(ErrorInfo.class);
        } catch (InvalidProtocolBufferException notErrorInfo) {
            throw new AssertionError("first status detail is not an ErrorInfo", notErrorInfo);
        }
    }

    /** The test client calls as open-banking-service does: with its ACCOUNT_LOOKUP token (ADR-0013). */
    @TestConfiguration(proxyBeanMethods = false)
    static class OpenBankingServiceToken {

        @Bean
        @GlobalClientInterceptor
        ClientInterceptor openBankingServiceToken() {
            return new BearerTokenAuthenticationInterceptor(TestTokens::openBankingService);
        }
    }
}
