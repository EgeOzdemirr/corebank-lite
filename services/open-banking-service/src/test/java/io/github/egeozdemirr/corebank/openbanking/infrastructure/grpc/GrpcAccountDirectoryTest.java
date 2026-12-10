package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountStatus;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.CustomerAccount;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetCustomerAccountRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.openbanking.application.AccountDirectoryUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.Iban;
import io.github.egeozdemirr.corebank.openbanking.application.OwnedAccount;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.time.Duration;
import java.util.Currency;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The translation of account-service's answers, over an in-process gRPC server (TLS and tokens: e2e). */
class GrpcAccountDirectoryTest {

    private static final AccountId ACCOUNT = new AccountId(UUID.randomUUID());
    private static final CustomerId OWNER = new CustomerId(UUID.randomUUID());
    private static final String IBAN = "TR039999900000000000000999";
    private static final Currency TRY = Currency.getInstance("TRY");

    private final AtomicReference<Answer> answer = new AtomicReference<>();
    private Server server;
    private ManagedChannel channel;
    private GrpcAccountDirectory directory;

    /** What the fake account-service answers next: an account, or a failure. */
    private record Answer(CustomerAccount account, Status failure) {
    }

    @BeforeEach
    void startAccountService() throws IOException {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor().addService(new ScriptedAccountService()).build()
                .start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        directory = new GrpcAccountDirectory(LedgerServiceGrpc.newBlockingStub(channel),
                new AccountServiceProperties(Duration.ofSeconds(2)));
    }

    /** Answers {@code GetCustomerAccount} with whatever {@link #answer} holds. */
    private final class ScriptedAccountService extends LedgerServiceGrpc.LedgerServiceImplBase {

        @Override
        public void getCustomerAccount(GetCustomerAccountRequest request,
                                       StreamObserver<CustomerAccount> responses) {
            Answer next = answer.get();
            if (next.failure() != null) {
                responses.onError(next.failure().asRuntimeException());
                return;
            }
            responses.onNext(next.account().toBuilder().setAccountId(request.getAccountId()).build());
            responses.onCompleted();
        }
    }

    @AfterEach
    void stopAccountService() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void activeAccount_isOpenAndOwned() {
        answer.set(new Answer(account(OWNER.toString(), AccountStatus.ACCOUNT_STATUS_ACTIVE), null));

        assertThat(directory.find(ACCOUNT)).contains(new OwnedAccount(ACCOUNT, OWNER, true, new Iban(IBAN), TRY));
    }

    @Test
    void closedAccount_isNotOpen() {
        answer.set(new Answer(account(OWNER.toString(), AccountStatus.ACCOUNT_STATUS_CLOSED), null));

        assertThat(directory.find(ACCOUNT)).contains(new OwnedAccount(ACCOUNT, OWNER, false, new Iban(IBAN), TRY));
    }

    @Test
    void accountWithoutANamedOwner_isNobodys() {
        answer.set(new Answer(account("", AccountStatus.ACCOUNT_STATUS_ACTIVE), null));

        assertThat(directory.find(ACCOUNT)).isEmpty();
    }

    @Test
    void notFound_isNoAccount() {
        answer.set(new Answer(null, Status.NOT_FOUND));

        assertThat(directory.find(ACCOUNT)).isEmpty();
    }

    @Test
    void otherFailures_meanTheQuestionWasNotAnswered() {
        for (Status failure : new Status[] {Status.UNAVAILABLE, Status.PERMISSION_DENIED, Status.DEADLINE_EXCEEDED}) {
            answer.set(new Answer(null, failure));

            assertThatThrownBy(() -> directory.find(ACCOUNT))
                    .isInstanceOf(AccountDirectoryUnavailableException.class);
        }
    }

    private static CustomerAccount account(String owner, AccountStatus status) {
        return CustomerAccount.newBuilder().setCustomerId(owner).setStatus(status)
                .setIban(IBAN).setCurrency(TRY.getCurrencyCode()).build();
    }
}
