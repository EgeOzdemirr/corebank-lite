package io.github.egeozdemirr.corebank.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.rpc.ErrorInfo;
import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.protobuf.StatusProto;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/** The gRPC statuses of token failures, shared by every service with an internal gRPC API (ADR-0013). */
class GrpcErrorsTest {

    private static final String DOMAIN = "some-service";

    @Test
    void status_carriesTheReasonAndDomain() throws Exception {
        StatusException status = GrpcErrors.status(DOMAIN, Status.Code.FAILED_PRECONDITION, "SOME_RULE", "Refused.");

        assertThat(status.getStatus().getCode()).isEqualTo(Status.Code.FAILED_PRECONDITION);
        assertThat(errorInfo(status).getReason()).isEqualTo("SOME_RULE");
        assertThat(errorInfo(status).getDomain()).isEqualTo(DOMAIN);
    }

    @Test
    void tokenFailures_keepGrpcsOwnCodes() throws Exception {
        assertFailure(new InvalidBearerTokenException("expired"), Status.Code.UNAUTHENTICATED,
                GrpcErrors.UNAUTHENTICATED);
        assertFailure(new AccessDeniedException("no role"), Status.Code.PERMISSION_DENIED, GrpcErrors.FORBIDDEN);
        assertFailure(new AuthenticationServiceException("keys unreachable"), Status.Code.UNAVAILABLE,
                GrpcErrors.TOKEN_VERIFICATION_UNAVAILABLE);
    }

    @Test
    void otherFailures_areLeftToTheService() {
        assertThat(GrpcErrors.securityFailure(DOMAIN, new IllegalStateException("boom"))).isEmpty();
    }

    private static void assertFailure(Exception failure, Status.Code code, String reason) throws Exception {
        StatusException status = GrpcErrors.securityFailure(DOMAIN, failure).orElseThrow();

        assertThat(status.getStatus().getCode()).isEqualTo(code);
        assertThat(errorInfo(status).getReason()).isEqualTo(reason);
        assertThat(status.getStatus().getDescription()).doesNotContain(failure.getMessage());
    }

    private static ErrorInfo errorInfo(StatusException status) throws Exception {
        return StatusProto.fromThrowable(status).getDetails(0).unpack(ErrorInfo.class);
    }
}
