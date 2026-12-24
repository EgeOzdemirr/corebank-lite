package io.github.egeozdemirr.corebank.security;

import io.grpc.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.grpc.client.interceptor.security.TokenSupplier;

/**
 * The {@link ServiceAccountToken} for another service's internal API (ADR-0013), sent by a gRPC client's
 * {@code BearerTokenAuthenticationInterceptor}. Spring gRPC's own {@code ClientCredentialsTokenSupplier} requests a new
 * token for every call; this one shares a token until it is due.
 *
 * <p>If no token can be had, the call is not sent: the failure becomes UNAVAILABLE without the called service's
 * {@code ErrorInfo}, which a caller treats as the called service being unreachable (for transfer-service: a posting's
 * outcome stays unknown and a lookup answers 503, ADR-0004, ADR-0005). The ERROR line names only the exception type:
 * messages of the token client can quote Keycloak's answer.
 */
public final class ServiceAccountTokenSupplier implements TokenSupplier {

    /** The authorized client is stored under this name; there is no user behind a client credentials token. */
    public static final String PRINCIPAL = ServiceAccountToken.PRINCIPAL;

    private static final Logger LOG = LoggerFactory.getLogger(ServiceAccountTokenSupplier.class);

    private final ServiceAccountToken serviceAccountToken;
    /** The called service, named by the client registration; only used in the failure's log line and status. */
    private final String target;

    ServiceAccountTokenSupplier(ServiceAccountToken serviceAccountToken, String target) {
        this.serviceAccountToken = serviceAccountToken;
        this.target = target;
    }

    @Override
    public String token() {
        try {
            return serviceAccountToken.value();
        } catch (ServiceTokenUnavailableException unavailable) {
            LOG.error("Service account token unavailable, {} not called: errorType={}", target,
                    unavailable.errorType());
            throw Status.UNAVAILABLE.withDescription("No service account token for " + target)
                    .withCause(unavailable).asRuntimeException();
        }
    }
}
