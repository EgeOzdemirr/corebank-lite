package io.github.egeozdemirr.corebank.transfer.support;

import com.google.protobuf.Any;
import com.google.protobuf.Timestamp;
import com.google.rpc.ErrorInfo;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.AccountStatus;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.CustomerAccount;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.FindCustomerAccountByIbanRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.GetCustomerAccountRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.PostTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.PostTransferResponse;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ReverseTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ReverseTransferResponse;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.protobuf.StatusProto;
import io.grpc.stub.StreamObserver;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Stand-in for account-service's ledger API. Tests register accounts and script how the next PostTransfer calls are
 * answered; once the script is empty every call is posted. Errors carry ErrorInfo like the real translator does.
 */
public class FakeLedgerService extends LedgerServiceGrpc.LedgerServiceImplBase {

    public static final Instant POSTED_AT = Instant.parse("2026-10-07T09:30:05Z");
    public static final Instant REVERSED_AT = Instant.parse("2026-10-08T10:00:05Z");
    private static final String ERROR_DOMAIN = "account-service";

    private final Map<String, CustomerAccount> accountsById = new ConcurrentHashMap<>();
    private final ConcurrentLinkedDeque<PostingAnswer> postingScript = new ConcurrentLinkedDeque<>();
    private final List<PostTransferRequest> postingRequests = new CopyOnWriteArrayList<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final Map<String, ConcurrentLinkedDeque<PostingAnswer>> postingScriptById = new ConcurrentHashMap<>();
    private final Map<String, ConcurrentLinkedDeque<ReversalAnswer>> reversalScriptById = new ConcurrentHashMap<>();
    private final List<ReverseTransferRequest> reversalRequests = new CopyOnWriteArrayList<>();
    private volatile boolean lookupsUnavailable;

    /** How the fake answers one PostTransfer call. */
    @FunctionalInterface
    public interface PostingAnswer {
        void answer(PostTransferRequest request, StreamObserver<PostTransferResponse> response);
    }

    /** How the fake answers one ReverseTransfer call. */
    @FunctionalInterface
    public interface ReversalAnswer {
        void answer(ReverseTransferRequest request, StreamObserver<ReverseTransferResponse> response);
    }

    public void reset() {
        accountsById.clear();
        postingScript.clear();
        postingScriptById.clear();
        postingRequests.clear();
        authorizations.clear();
        reversalScriptById.clear();
        reversalRequests.clear();
        lookupsUnavailable = false;
    }

    /** An account of {@link TestTokens#CUSTOMER}, the customer of the maker's test token. */
    public void addAccount(String accountId, String iban, String currency, boolean active) {
        addAccount(accountId, iban, currency, active, TestTokens.CUSTOMER.toString());
    }

    /** {@code customerId} empty: an account-service older than the field, which names no owner. */
    public void addAccount(String accountId, String iban, String currency, boolean active, String customerId) {
        accountsById.put(accountId, CustomerAccount.newBuilder().setAccountId(accountId).setIban(iban)
                .setCurrency(currency).setCustomerId(customerId)
                .setStatus(active ? AccountStatus.ACCOUNT_STATUS_ACTIVE : AccountStatus.ACCOUNT_STATUS_CLOSED)
                .build());
    }

    public void makeLookupsUnavailable() {
        lookupsUnavailable = true;
    }

    public void makeLookupsAvailable() {
        lookupsUnavailable = false;
    }

    public void scriptPostings(PostingAnswer... answers) {
        postingScript.addAll(List.of(answers));
    }

    /**
     * Answers for one posting id only, used before the shared script. Jobs post every due transfer in the shared
     * database, including those other tests left behind, which would otherwise take the shared script's answers.
     */
    public void scriptPostingsFor(String postingId, PostingAnswer... answers) {
        postingScriptById.computeIfAbsent(postingId, id -> new ConcurrentLinkedDeque<>()).addAll(List.of(answers));
    }

    /** Answers for one reversal id; once they are used up, every reversal is posted at {@link #REVERSED_AT}. */
    public void scriptReversalsFor(String reversalId, ReversalAnswer... answers) {
        reversalScriptById.computeIfAbsent(reversalId, id -> new ConcurrentLinkedDeque<>()).addAll(List.of(answers));
    }

    public List<ReverseTransferRequest> reversalRequests() {
        return List.copyOf(reversalRequests);
    }

    /** The {@code authorization} header of every call that reached the fake, in order; empty when none was sent. */
    public List<String> authorizations() {
        return List.copyOf(authorizations);
    }

    void recordAuthorization(String authorization) {
        authorizations.add(authorization == null ? "" : authorization);
    }

    public List<PostTransferRequest> postingRequests() {
        return List.copyOf(postingRequests);
    }

    public static PostingAnswer posted() {
        return (request, response) -> complete(response, PostTransferResponse.newBuilder()
                .setPostingId(request.getPostingId())
                .setPostedAt(Timestamp.newBuilder()
                        .setSeconds(POSTED_AT.getEpochSecond())
                        .setNanos(POSTED_AT.getNano()))
                .build());
    }

    public static ReversalAnswer reversed() {
        return (request, response) -> complete(response, ReverseTransferResponse.newBuilder()
                .setReversalPostingId(request.getReversalPostingId())
                .setOriginalPostingId(request.getOriginalPostingId())
                .setPostedAt(Timestamp.newBuilder()
                        .setSeconds(REVERSED_AT.getEpochSecond())
                        .setNanos(REVERSED_AT.getNano()))
                .build());
    }

    /** A reversal refused as the real GrpcExceptionTranslator answers: a status code plus ErrorInfo. */
    public static ReversalAnswer refuseReversalWith(Status.Code code, String errorCode) {
        return (request, response) -> response.onError(withErrorInfo(code, errorCode));
    }

    /** As the gRPC library or a proxy answers a reversal: a status code without any ErrorInfo. */
    public static ReversalAnswer failReversalWithoutErrorInfo(Status.Code code) {
        return (request, response) -> response.onError(code.toStatus().asRuntimeException());
    }

    /** As the real GrpcExceptionTranslator answers: a status code plus ErrorInfo from account-service. */
    public static PostingAnswer failWith(Status.Code code, String errorCode) {
        return (request, response) -> response.onError(withErrorInfo(code, errorCode));
    }

    /** As the gRPC library or a proxy answers: a status code without any ErrorInfo. */
    public static PostingAnswer failWithoutErrorInfo(Status.Code code) {
        return (request, response) -> response.onError(code.toStatus().asRuntimeException());
    }

    /** Answers only after {@code delay}, long after a short deadline has passed. */
    public static PostingAnswer slow(Duration delay) {
        return after(delay, posted());
    }

    /** Waits for {@code delay}, then answers as {@code answer} would. */
    public static PostingAnswer after(Duration delay, PostingAnswer answer) {
        return (request, response) -> {
            try {
                Thread.sleep(delay);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            answer.answer(request, response);
        };
    }

    @Override
    public void getCustomerAccount(GetCustomerAccountRequest request, StreamObserver<CustomerAccount> response) {
        answerLookup(Optional.ofNullable(accountsById.get(request.getAccountId())), response);
    }

    @Override
    public void findCustomerAccountByIban(FindCustomerAccountByIbanRequest request,
                                          StreamObserver<CustomerAccount> response) {
        answerLookup(accountsById.values().stream()
                .filter(account -> account.getIban().equals(request.getIban())).findFirst(), response);
    }

    @Override
    public void postTransfer(PostTransferRequest request, StreamObserver<PostTransferResponse> response) {
        postingRequests.add(request);
        PostingAnswer answer = Optional.ofNullable(postingScriptById.get(request.getPostingId()))
                .map(ConcurrentLinkedDeque::pollFirst)
                .or(() -> Optional.ofNullable(postingScript.pollFirst()))
                .orElse(posted());
        answer.answer(request, response);
    }

    @Override
    public void reverseTransfer(ReverseTransferRequest request, StreamObserver<ReverseTransferResponse> response) {
        reversalRequests.add(request);
        Optional.ofNullable(reversalScriptById.get(request.getReversalPostingId()))
                .map(ConcurrentLinkedDeque::pollFirst)
                .orElse(reversed())
                .answer(request, response);
    }

    private void answerLookup(Optional<CustomerAccount> account, StreamObserver<CustomerAccount> response) {
        if (lookupsUnavailable) {
            response.onError(Status.UNAVAILABLE.asRuntimeException());
            return;
        }
        account.ifPresentOrElse(found -> complete(response, found),
                () -> response.onError(withErrorInfo(Status.Code.NOT_FOUND, "ACCOUNT_NOT_FOUND")));
    }

    private static StatusRuntimeException withErrorInfo(Status.Code code, String errorCode) {
        return StatusProto.toStatusRuntimeException(com.google.rpc.Status.newBuilder()
                .setCode(code.value())
                .setMessage(errorCode)
                .addDetails(Any.pack(ErrorInfo.newBuilder().setReason(errorCode).setDomain(ERROR_DOMAIN).build()))
                .build());
    }

    private static <T> void complete(StreamObserver<T> response, T message) {
        response.onNext(message);
        response.onCompleted();
    }
}
