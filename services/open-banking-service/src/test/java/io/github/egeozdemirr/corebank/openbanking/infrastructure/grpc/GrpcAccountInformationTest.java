package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.protobuf.Timestamp;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountBalance;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntries;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountEntry;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountInformationServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetAccountBalanceRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ListAccountEntriesRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.MonetaryAmount;
import io.github.egeozdemirr.corebank.openbanking.application.AccountDirectoryUnavailableException;
import io.github.egeozdemirr.corebank.openbanking.application.EntryDirection;
import io.github.egeozdemirr.corebank.openbanking.application.EntryPage;
import io.github.egeozdemirr.corebank.openbanking.application.PageRequest;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.grpc.ManagedChannel;
import io.grpc.Server;
import io.grpc.Status;
import io.grpc.inprocess.InProcessChannelBuilder;
import io.grpc.inprocess.InProcessServerBuilder;
import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The translation of account-service's balances and ledger lines, over an in-process gRPC server. */
class GrpcAccountInformationTest {

    private static final AccountId ACCOUNT = new AccountId(UUID.randomUUID());
    private static final Instant POSTED_AT = Instant.parse("2026-12-10T09:00:00.123456Z");
    private static final MonetaryAmount AMOUNT =
            MonetaryAmount.newBuilder().setAmount("75.00").setCurrency("TRY").build();

    private final AtomicReference<Status> failure = new AtomicReference<>();
    private final AtomicReference<ListAccountEntriesRequest> askedEntries = new AtomicReference<>();
    private Server server;
    private ManagedChannel channel;
    private GrpcAccountInformation information;

    @BeforeEach
    void startAccountService() throws IOException {
        String name = InProcessServerBuilder.generateName();
        server = InProcessServerBuilder.forName(name).directExecutor().addService(new ScriptedAccountService())
                .build().start();
        channel = InProcessChannelBuilder.forName(name).directExecutor().build();
        information = new GrpcAccountInformation(AccountInformationServiceGrpc.newBlockingStub(channel),
                new AccountServiceProperties(Duration.ofSeconds(2)));
    }

    /** Answers with one 75.00 TRY credit, or with {@link #failure} when it is set. */
    private final class ScriptedAccountService
            extends AccountInformationServiceGrpc.AccountInformationServiceImplBase {

        @Override
        public void getAccountBalance(GetAccountBalanceRequest request, StreamObserver<AccountBalance> responses) {
            if (failed(responses)) {
                return;
            }
            responses.onNext(AccountBalance.newBuilder().setAccountId(request.getAccountId()).setBalance(AMOUNT)
                    .build());
            responses.onCompleted();
        }

        @Override
        public void listAccountEntries(ListAccountEntriesRequest request, StreamObserver<AccountEntries> responses) {
            if (failed(responses)) {
                return;
            }
            askedEntries.set(request);
            responses.onNext(AccountEntries.newBuilder().setPage(request.getPage()).setSize(request.getSize())
                    .setTotalEntries(1).addEntries(AccountEntry.newBuilder()
                            .setEntryId(UUID.randomUUID().toString()).setPostingId(UUID.randomUUID().toString())
                            .setPostingType("OPENING_DEPOSIT").setDirection("CREDIT").setAmount(AMOUNT)
                            .setPostedAt(Timestamp.newBuilder().setSeconds(POSTED_AT.getEpochSecond())
                                    .setNanos(POSTED_AT.getNano())))
                    .build());
            responses.onCompleted();
        }

        private boolean failed(StreamObserver<?> responses) {
            Status next = failure.get();
            if (next != null) {
                responses.onError(next.asRuntimeException());
            }
            return next != null;
        }
    }

    @AfterEach
    void stopAccountService() {
        channel.shutdownNow();
        server.shutdownNow();
    }

    @Test
    void balance_keepsTheDecimalAmountAndCurrency() {
        assertThat(information.balanceOf(ACCOUNT)).hasValueSatisfying(balance -> {
            assertThat(balance.accountId()).isEqualTo(ACCOUNT);
            assertThat(balance.balance().value()).isEqualByComparingTo("75.00");
            assertThat(balance.balance().value().scale()).isEqualTo(2);
            assertThat(balance.balance().currency().getCurrencyCode()).isEqualTo("TRY");
        });
    }

    @Test
    void entries_areTranslatedLineByLine_forThePageAskedFor() {
        EntryPage page = information.entriesOf(ACCOUNT, new PageRequest(2, 7)).orElseThrow();

        assertThat(askedEntries.get().getAccountId()).isEqualTo(ACCOUNT.value().toString());
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.size()).isEqualTo(7);
        assertThat(page.totalEntries()).isEqualTo(1);
        assertThat(page.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.direction()).isEqualTo(EntryDirection.CREDIT);
            assertThat(entry.postingType()).isEqualTo("OPENING_DEPOSIT");
            assertThat(entry.amount().value()).isEqualByComparingTo("75.00");
            assertThat(entry.postedAt()).isEqualTo(POSTED_AT);
        });
    }

    @Test
    void notFound_isNoCustomerAccount() {
        failure.set(Status.NOT_FOUND);

        assertThat(information.balanceOf(ACCOUNT)).isEmpty();
        assertThat(information.entriesOf(ACCOUNT, new PageRequest(0, 1))).isEmpty();
    }

    @Test
    void otherFailures_meanAccountServiceCouldNotAnswer() {
        for (Status next : new Status[] {Status.UNAVAILABLE, Status.PERMISSION_DENIED, Status.DEADLINE_EXCEEDED}) {
            failure.set(next);

            assertThatThrownBy(() -> information.balanceOf(ACCOUNT))
                    .isInstanceOf(AccountDirectoryUnavailableException.class);
            assertThatThrownBy(() -> information.entriesOf(ACCOUNT, new PageRequest(0, 1)))
                    .isInstanceOf(AccountDirectoryUnavailableException.class);
        }
    }
}
