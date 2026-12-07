package io.github.egeozdemirr.corebank.transfer.infrastructure.grpc;

import com.google.protobuf.Timestamp;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.LedgerServiceGrpc;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.MonetaryAmount;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.PostTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.PostTransferResponse;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ReverseTransferRequest;
import io.github.egeozdemirr.corebank.contracts.grpc.ledger.v1.ReverseTransferResponse;
import io.github.egeozdemirr.corebank.transfer.application.PostingOutcome;
import io.github.egeozdemirr.corebank.transfer.application.ReversalPostingOutcome;
import io.github.egeozdemirr.corebank.transfer.application.port.LedgerPostingGateway;
import io.github.egeozdemirr.corebank.transfer.application.port.LedgerReversalGateway;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalRejection;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.FailureReason;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferOrder;
import io.grpc.Deadline;
import io.grpc.StatusRuntimeException;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.stereotype.Component;

/**
 * Posts over gRPC with an id chosen by transfer-service, so every attempt is safe to repeat: the transfer id for a
 * transfer (ADR-0004), the reversal id for its compensating posting (ADR-0009). Only an aborted call is retried, with
 * exponential backoff, and all attempts together stay within the posting budget: the policy's timeout stops further
 * retries, and each call's deadline is cut to what is left of the budget (ADR-0005).
 */
@Component
class GrpcLedgerPostingGateway implements LedgerPostingGateway, LedgerReversalGateway {

    private static final Logger LOG = LoggerFactory.getLogger(GrpcLedgerPostingGateway.class);
    private static final String NO_ERROR_CODE = "none";

    private final LedgerServiceGrpc.LedgerServiceBlockingStub ledger;
    private final AccountServiceProperties properties;
    private final RetryTemplate retryTemplate;

    GrpcLedgerPostingGateway(LedgerServiceGrpc.LedgerServiceBlockingStub ledger, AccountServiceProperties properties) {
        this.ledger = ledger;
        this.properties = properties;
        AccountServiceProperties.Retry retry = properties.retry();
        this.retryTemplate = new RetryTemplate(RetryPolicy.builder()
                .maxRetries(retry.maxRetries())
                .delay(retry.initialDelay())
                .multiplier(retry.multiplier().doubleValue())
                .maxDelay(retry.maxDelay())
                .timeout(properties.postingBudget())
                .predicate(GrpcOutcomeClassifier::isRetryable)
                .build());
    }

    @Override
    public PostingOutcome post(TransferId transferId, TransferOrder order) {
        PostTransferRequest request = PostTransferRequest.newBuilder()
                .setPostingId(transferId.value().toString())
                .setDebitAccountId(order.source().accountId().value().toString())
                .setCreditAccountId(order.target().accountId().value().toString())
                .setAmount(MonetaryAmount.newBuilder()
                        .setAmount(order.amount().amount().toPlainString())
                        .setCurrency(order.amount().currency().getCurrencyCode()))
                .build();
        Deadline budget = newBudget();
        try {
            PostTransferResponse response = retryTemplate.execute(() -> within(budget).postTransfer(request));
            return new PostingOutcome.Posted(instantOf(response.getPostedAt()));
        } catch (RetryException stopped) {
            Failure failure = classify(transferId, transferId.toString(), stopped.getLastException());
            return switch (failure.kind()) {
                case DEFINITE_REJECTION -> new PostingOutcome.Rejected(new FailureReason(failure.errorCode()));
                case ID_CONFLICT -> new PostingOutcome.IdConflict();
                case ALREADY_REVERSED, RETRYABLE, UNKNOWN -> new PostingOutcome.Unknown(failure.cause());
            };
        }
    }

    /** The original posting's id is the transfer id (ADR-0004); the reversal posting's id is the reversal id. */
    @Override
    public ReversalPostingOutcome reverse(ReversalId reversalId, TransferId transferId) {
        ReverseTransferRequest request = ReverseTransferRequest.newBuilder()
                .setReversalPostingId(reversalId.value().toString())
                .setOriginalPostingId(transferId.value().toString())
                .build();
        Deadline budget = newBudget();
        try {
            ReverseTransferResponse response = retryTemplate.execute(() -> within(budget).reverseTransfer(request));
            return new ReversalPostingOutcome.Posted(instantOf(response.getPostedAt()));
        } catch (RetryException stopped) {
            Failure failure = classify(transferId, reversalId.toString(), stopped.getLastException());
            return switch (failure.kind()) {
                case DEFINITE_REJECTION -> new ReversalPostingOutcome.Refused(
                        new ReversalRejection(failure.errorCode()));
                case ID_CONFLICT -> new ReversalPostingOutcome.IdConflict();
                case ALREADY_REVERSED -> new ReversalPostingOutcome.AlreadyReversed();
                case RETRYABLE, UNKNOWN -> new ReversalPostingOutcome.Unknown(failure.cause());
            };
        }
    }

    private Deadline newBudget() {
        return Deadline.after(properties.postingBudget().toNanos(), TimeUnit.NANOSECONDS);
    }

    private LedgerServiceGrpc.LedgerServiceBlockingStub within(Deadline budget) {
        Deadline callDeadline = Deadline.after(properties.callDeadline().toNanos(), TimeUnit.NANOSECONDS)
                .minimum(budget);
        return ledger.withDeadline(callDeadline);
    }

    /**
     * Logs an unknown outcome with identifiers and codes only. The status description, its cause and any exception
     * message are free text from the other side or the library and could carry personal data, so they are never
     * logged.
     */
    private static Failure classify(TransferId transferId, String postingId, Throwable failure) {
        if (!(failure instanceof StatusRuntimeException rejection)) {
            String failureType = failure.getClass().getSimpleName();
            LOG.warn("Posting outcome unknown: transferId={} postingId={} failureType={}", transferId, postingId,
                    failureType);
            return new Failure(GrpcOutcomeClassifier.Kind.UNKNOWN, Optional.empty(), failureType);
        }
        GrpcOutcomeClassifier.Classification classification = GrpcOutcomeClassifier.classify(rejection);
        String statusCode = rejection.getStatus().getCode().name();
        GrpcOutcomeClassifier.Kind kind = classification.kind();
        if (kind == GrpcOutcomeClassifier.Kind.RETRYABLE || kind == GrpcOutcomeClassifier.Kind.UNKNOWN) {
            if (GrpcOutcomeClassifier.refusesOurCredentials(rejection)) {
                LOG.error("account-service refused the service account token, posting outcome unknown: "
                        + "transferId={} postingId={} grpcStatus={}", transferId, postingId, statusCode);
            } else {
                LOG.warn("Posting outcome unknown: transferId={} postingId={} grpcStatus={} errorCode={}",
                        transferId, postingId, statusCode, classification.errorCode().orElse(NO_ERROR_CODE));
            }
        }
        return new Failure(kind, classification.errorCode(), statusCode);
    }

    private static Instant instantOf(Timestamp timestamp) {
        return Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos());
    }

    /**
     * A classified failure. {@code cause}: the gRPC status or the exception type, reported for an unknown outcome;
     * {@code errorCode} is present for every kind but UNKNOWN without ErrorInfo.
     */
    private record Failure(GrpcOutcomeClassifier.Kind kind, Optional<String> code, String cause) {

        String errorCode() {
            return code.orElseThrow();
        }
    }
}
