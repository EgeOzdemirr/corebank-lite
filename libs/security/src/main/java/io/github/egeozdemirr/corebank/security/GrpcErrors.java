package io.github.egeozdemirr.corebank.security;

import com.google.protobuf.Any;
import com.google.rpc.ErrorInfo;
import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.protobuf.StatusProto;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;

/**
 * The gRPC side of the token rules for every service with an internal gRPC API (ADR-0013): a status always carries a
 * {@code google.rpc.ErrorInfo} whose reason is the stable error code and whose domain names the answering service, so
 * a caller can tell a definite rejection from an unknown outcome. Failures of the access token keep gRPC's own codes
 * and are never definite rejections; their messages are never logged because they may describe the token.
 */
public final class GrpcErrors {

    public static final String UNAUTHENTICATED = "UNAUTHENTICATED";
    public static final String FORBIDDEN = "FORBIDDEN";
    public static final String TOKEN_VERIFICATION_UNAVAILABLE = "TOKEN_VERIFICATION_UNAVAILABLE";

    private static final Logger LOG = LoggerFactory.getLogger(GrpcErrors.class);

    private GrpcErrors() {
    }

    /** A status with the given code and an {@code ErrorInfo} of {@code reason} in {@code domain}. */
    public static StatusException status(String domain, Status.Code code, String reason, String message) {
        ErrorInfo errorInfo = ErrorInfo.newBuilder().setReason(reason).setDomain(domain).build();
        com.google.rpc.Status status = com.google.rpc.Status.newBuilder()
                .setCode(code.value())
                .setMessage(message)
                .addDetails(Any.pack(errorInfo))
                .build();
        return StatusProto.toStatusException(status);
    }

    /** The status of a failure of the access token, or empty if {@code exception} is no such failure. */
    public static Optional<StatusException> securityFailure(String domain, Throwable exception) {
        return switch (exception) {
            // The token could not be checked (the realm's keys are unreachable): not the caller's fault, try again.
            case AuthenticationServiceException unverifiable -> {
                LOG.error("Access token could not be verified: errorType={}", rootTypeOf(unverifiable));
                yield Optional.of(status(domain, Status.Code.UNAVAILABLE, TOKEN_VERIFICATION_UNAVAILABLE,
                        "The access token could not be verified; retry."));
            }
            case AuthenticationException rejected -> {
                LOG.warn("gRPC call without a valid access token: errorType={}", rejected.getClass().getSimpleName());
                yield Optional.of(status(domain, Status.Code.UNAUTHENTICATED, UNAUTHENTICATED,
                        "A valid access token is required."));
            }
            case AccessDeniedException denied -> {
                LOG.warn("gRPC call without the required role: errorType={}", denied.getClass().getSimpleName());
                yield Optional.of(status(domain, Status.Code.PERMISSION_DENIED, FORBIDDEN,
                        "The access token lacks the required role."));
            }
            default -> Optional.empty();
        };
    }

    private static String rootTypeOf(Throwable exception) {
        Throwable root = exception;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getClass().getSimpleName();
    }
}
