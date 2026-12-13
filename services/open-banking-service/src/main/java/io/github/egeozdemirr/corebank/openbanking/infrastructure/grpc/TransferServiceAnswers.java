package io.github.egeozdemirr.corebank.openbanking.infrastructure.grpc;

import com.google.protobuf.Any;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.rpc.ErrorInfo;
import io.grpc.Status;
import io.grpc.protobuf.StatusProto;
import java.util.Optional;
import java.util.Set;

/**
 * When transfer-service's failure is a definite refusal of a payment (ADR-0004's rule, ADR-0026): only a status that
 * refuses the request itself, carrying an ErrorInfo from transfer-service whose code is not about this service's own
 * token. Everything else (UNAVAILABLE, DEADLINE_EXCEEDED, INTERNAL, anything a proxy or the gRPC library produced, a
 * refused token) leaves the outcome unknown: the transfer may exist, so the payment is not failed.
 */
final class TransferServiceAnswers {

    static final String ERROR_DOMAIN = "transfer-service";

    private static final Set<Status.Code> REFUSALS = Set.of(Status.Code.INVALID_ARGUMENT, Status.Code.NOT_FOUND,
            Status.Code.FAILED_PRECONDITION, Status.Code.PERMISSION_DENIED, Status.Code.ALREADY_EXISTS);
    /** libs/security's codes for a token transfer-service did not accept: a configuration fault, not a refusal. */
    private static final Set<String> TOKEN_FAILURES = Set.of("UNAUTHENTICATED", "FORBIDDEN",
            "TOKEN_VERIFICATION_UNAVAILABLE");

    private TransferServiceAnswers() {
    }

    /** transfer-service's error code if {@code failure} definitely refused the payment. */
    static Optional<String> refusalCode(Throwable failure) {
        if (!REFUSALS.contains(Status.fromThrowable(failure).getCode())) {
            return Optional.empty();
        }
        return errorCode(failure).filter(code -> !TOKEN_FAILURES.contains(code));
    }

    private static Optional<String> errorCode(Throwable failure) {
        com.google.rpc.Status details = StatusProto.fromThrowable(failure);
        if (details == null) {
            return Optional.empty();
        }
        return details.getDetailsList().stream()
                .filter(detail -> detail.is(ErrorInfo.class))
                .map(TransferServiceAnswers::unpack)
                .flatMap(Optional::stream)
                .filter(info -> ERROR_DOMAIN.equals(info.getDomain()))
                .map(ErrorInfo::getReason)
                .findFirst();
    }

    /** A detail that claims to be an ErrorInfo but does not parse proves nothing, so it counts as absent. */
    private static Optional<ErrorInfo> unpack(Any detail) {
        try {
            return Optional.of(detail.unpack(ErrorInfo.class));
        } catch (InvalidProtocolBufferException unreadable) {
            return Optional.empty();
        }
    }
}
