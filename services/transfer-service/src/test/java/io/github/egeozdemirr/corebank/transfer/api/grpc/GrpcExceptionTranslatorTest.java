package io.github.egeozdemirr.corebank.transfer.api.grpc;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.rpc.ErrorInfo;
import io.github.egeozdemirr.corebank.transfer.application.AccountServiceUnavailableException;
import io.github.egeozdemirr.corebank.transfer.domain.account.AccountId;
import io.github.egeozdemirr.corebank.transfer.domain.exception.DailyLimitExceededException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.ErrorCategory;
import io.github.egeozdemirr.corebank.transfer.domain.exception.PaymentIdConflictException;
import io.github.egeozdemirr.corebank.transfer.domain.exception.SourceAccountNotOwnedException;
import io.github.egeozdemirr.corebank.transfer.support.TestTransfers;
import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.protobuf.StatusProto;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;

/** Every status of the payment initiation API carries the error code and the domain transfer-service (ADR-0026). */
class GrpcExceptionTranslatorTest {

    private final GrpcExceptionTranslator translator = new GrpcExceptionTranslator();

    @ParameterizedTest
    @EnumSource(ErrorCategory.class)
    void everyCategory_hasACode(ErrorCategory category) {
        assertThat(GrpcExceptionTranslator.codeFor(category)).isNotNull();
    }

    @Test
    void ruleViolations_areDefiniteRejectionsWithTheirCode() {
        assertStatus(new DailyLimitExceededException(TestTransfers.money("2.00"), TestTransfers.money("1.00")),
                Status.Code.FAILED_PRECONDITION, "DAILY_LIMIT_EXCEEDED");
        assertStatus(new SourceAccountNotOwnedException(new AccountId(UUID.randomUUID())),
                Status.Code.PERMISSION_DENIED, "SOURCE_ACCOUNT_NOT_OWNED");
        assertStatus(new PaymentIdConflictException(), Status.Code.ALREADY_EXISTS, "PAYMENT_ID_CONFLICT");
    }

    @Test
    void unreadableRequest_isInvalidArgument() {
        assertStatus(new InvalidGrpcRequestException("payment_id must be a UUID"), Status.Code.INVALID_ARGUMENT,
                GrpcExceptionTranslator.INVALID_REQUEST);
    }

    /** Nothing was recorded, or nothing is known: the caller asks again with the same payment id. */
    @Test
    void unknownOutcomes_keepCodesTheCallerRetries() {
        assertStatus(new AccountServiceUnavailableException("lookup failed", new IllegalStateException()),
                Status.Code.UNAVAILABLE, GrpcExceptionTranslator.ACCOUNT_SERVICE_UNAVAILABLE);
        assertStatus(new OptimisticLockingFailureException("changed"), Status.Code.ABORTED,
                GrpcExceptionTranslator.CONCURRENT_MODIFICATION);
        assertStatus(new IllegalStateException("bug"), Status.Code.INTERNAL, GrpcExceptionTranslator.INTERNAL_ERROR);
    }

    @Test
    void tokenFailures_areTranslatedLikeInEveryService() {
        assertStatus(new AccessDeniedException("no role"), Status.Code.PERMISSION_DENIED, "FORBIDDEN");
    }

    private void assertStatus(Exception exception, Status.Code code, String reason) {
        StatusException status = translator.handleException(exception);

        assertThat(status.getStatus().getCode()).isEqualTo(code);
        ErrorInfo errorInfo = errorInfo(status);
        assertThat(errorInfo.getReason()).isEqualTo(reason);
        assertThat(errorInfo.getDomain()).isEqualTo(GrpcExceptionTranslator.ERROR_DOMAIN);
    }

    private static ErrorInfo errorInfo(StatusException status) {
        try {
            return StatusProto.fromThrowable(status).getDetails(0).unpack(ErrorInfo.class);
        } catch (InvalidProtocolBufferException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
