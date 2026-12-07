package io.github.egeozdemirr.corebank.transfer.infrastructure.grpc;

import com.google.protobuf.Any;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.rpc.ErrorInfo;
import io.grpc.Status;
import io.grpc.protobuf.StatusProto;
import java.util.Optional;
import java.util.Set;

/**
 * The single implementation of the ADR-0004 rule. A failure is a definite rejection only if its status is
 * INVALID_ARGUMENT, NOT_FOUND or FAILED_PRECONDITION <em>and</em> it carries an ErrorInfo from account-service.
 * Everything else, explicitly including INTERNAL and UNKNOWN and any status produced by the gRPC library or a proxy
 * (no ErrorInfo), leaves the outcome unknown. That includes every failure of transfer-service's own credentials
 * (ADR-0013): no token could be had, or account-service refused it.
 */
final class GrpcOutcomeClassifier {

    static final String ERROR_DOMAIN = "account-service";
    static final String POSTING_ID_CONFLICT = "POSTING_ID_CONFLICT";
    static final String POSTING_ALREADY_REVERSED = "POSTING_ALREADY_REVERSED";

    private static final Set<Status.Code> DEFINITE_REJECTIONS =
            Set.of(Status.Code.INVALID_ARGUMENT, Status.Code.NOT_FOUND, Status.Code.FAILED_PRECONDITION);
    private static final Set<Status.Code> CREDENTIAL_REJECTIONS =
            Set.of(Status.Code.UNAUTHENTICATED, Status.Code.PERMISSION_DENIED);

    enum Kind {
        DEFINITE_REJECTION,
        ID_CONFLICT,
        /** The original posting was reversed under another reversal id (ADR-0009); only a reversal gets this. */
        ALREADY_REVERSED,
        RETRYABLE,
        UNKNOWN
    }

    /** {@code errorCode} is present only when account-service itself produced the failure. */
    record Classification(Kind kind, Optional<String> errorCode) {
    }

    private GrpcOutcomeClassifier() {
    }

    static Classification classify(Throwable failure) {
        Optional<String> errorCode = accountServiceErrorCode(failure);
        return new Classification(kindOf(Status.fromThrowable(failure).getCode(), errorCode), errorCode);
    }

    /** account-service refused the service account token: a configuration fault someone must look at (ERROR). */
    static boolean refusesOurCredentials(Throwable failure) {
        return CREDENTIAL_REJECTIONS.contains(Status.fromThrowable(failure).getCode());
    }

    static boolean isRetryable(Throwable failure) {
        return classify(failure).kind() == Kind.RETRYABLE;
    }

    private static Kind kindOf(Status.Code code, Optional<String> errorCode) {
        if (errorCode.isEmpty()) {
            return Kind.UNKNOWN;
        }
        if (DEFINITE_REJECTIONS.contains(code)) {
            return Kind.DEFINITE_REJECTION;
        }
        return switch (code) {
            case ALREADY_EXISTS -> alreadyExistsKind(errorCode.get());
            case ABORTED -> Kind.RETRYABLE;
            default -> Kind.UNKNOWN;
        };
    }

    private static Kind alreadyExistsKind(String errorCode) {
        return switch (errorCode) {
            case POSTING_ID_CONFLICT -> Kind.ID_CONFLICT;
            case POSTING_ALREADY_REVERSED -> Kind.ALREADY_REVERSED;
            default -> Kind.UNKNOWN;
        };
    }

    private static Optional<String> accountServiceErrorCode(Throwable failure) {
        com.google.rpc.Status details = StatusProto.fromThrowable(failure);
        if (details == null) {
            return Optional.empty();
        }
        return details.getDetailsList().stream()
                .filter(detail -> detail.is(ErrorInfo.class))
                .map(GrpcOutcomeClassifier::unpack)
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
