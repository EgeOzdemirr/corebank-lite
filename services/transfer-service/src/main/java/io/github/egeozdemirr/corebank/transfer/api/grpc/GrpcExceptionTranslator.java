package io.github.egeozdemirr.corebank.transfer.api.grpc;

import io.github.egeozdemirr.corebank.security.GrpcErrors;
import io.github.egeozdemirr.corebank.transfer.application.AccountServiceUnavailableException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.DomainException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ErrorCategory;
import io.grpc.Status;
import io.grpc.StatusException;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.grpc.server.exception.GrpcExceptionHandler;
import org.springframework.stereotype.Component;

/**
 * The single translation point from exceptions to gRPC statuses of the payment initiation API (ADR-0026). Every
 * status carries a {@code google.rpc.ErrorInfo} whose reason is the stable error code (the same as in the HTTP API's
 * problem details) and whose domain is {@code transfer-service}, so open-banking-service can tell a definite
 * rejection from an unknown outcome. Failures of the access token are translated by {@link GrpcErrors}.
 */
@Component
public class GrpcExceptionTranslator implements GrpcExceptionHandler {

    static final String ERROR_DOMAIN = "transfer-service";
    static final String INVALID_REQUEST = "INVALID_REQUEST";
    static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    static final String ACCOUNT_SERVICE_UNAVAILABLE = "ACCOUNT_SERVICE_UNAVAILABLE";
    static final String CONCURRENT_MODIFICATION = "CONCURRENT_MODIFICATION";

    private static final Logger LOG = LoggerFactory.getLogger(GrpcExceptionTranslator.class);

    private static final Map<ErrorCategory, Status.Code> CODE_BY_CATEGORY = Map.of(
            ErrorCategory.INVALID_INPUT, Status.Code.INVALID_ARGUMENT,
            ErrorCategory.NOT_FOUND, Status.Code.NOT_FOUND,
            ErrorCategory.RULE_VIOLATION, Status.Code.FAILED_PRECONDITION,
            ErrorCategory.CONFLICT, Status.Code.ALREADY_EXISTS,
            ErrorCategory.FORBIDDEN, Status.Code.PERMISSION_DENIED);

    @Override
    public StatusException handleException(Throwable exception) {
        return GrpcErrors.securityFailure(ERROR_DOMAIN, exception).orElseGet(() -> switch (exception) {
            case DomainException domain -> rejected(domain);
            case InvalidGrpcRequestException invalid ->
                    status(Status.Code.INVALID_ARGUMENT, INVALID_REQUEST, invalid.getMessage());
            // Nothing was recorded; the caller asks again with the same payment id.
            case AccountServiceUnavailableException unavailable -> {
                LOG.warn("account-service unavailable: {}", unavailable.getMessage());
                yield status(Status.Code.UNAVAILABLE, ACCOUNT_SERVICE_UNAVAILABLE,
                        "account-service did not answer; nothing was recorded, try again.");
            }
            case OptimisticLockingFailureException conflict -> {
                LOG.info("Concurrent modification detected: {}", conflict.getMessage());
                yield status(Status.Code.ABORTED, CONCURRENT_MODIFICATION, "The transfer was changed; try again.");
            }
            default -> {
                LOG.error("Unexpected error in gRPC call", exception);
                yield status(Status.Code.INTERNAL, INTERNAL_ERROR, "An unexpected error occurred.");
            }
        });
    }

    static Status.Code codeFor(ErrorCategory category) {
        return CODE_BY_CATEGORY.get(category);
    }

    private static StatusException rejected(DomainException exception) {
        LOG.info("gRPC request rejected: {} - {}", exception.errorCode(), exception.getMessage());
        return status(codeFor(exception.category()), exception.errorCode(), exception.getMessage());
    }

    private static StatusException status(Status.Code code, String errorCode, String message) {
        return GrpcErrors.status(ERROR_DOMAIN, code, errorCode, message);
    }
}
