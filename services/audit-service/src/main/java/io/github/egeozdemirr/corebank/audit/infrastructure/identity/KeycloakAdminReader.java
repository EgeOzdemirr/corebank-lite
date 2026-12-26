package io.github.egeozdemirr.corebank.audit.infrastructure.identity;

import io.github.egeozdemirr.corebank.audit.application.IdentityEventsUnavailableException;
import io.github.egeozdemirr.corebank.security.ServiceTokenUnavailableException;
import java.util.function.Supplier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** GET requests to Keycloak's admin API. Of a failure only its kind goes on: a message can quote Keycloak's answer. */
class KeycloakAdminReader {

    private final RestClient http;
    private final Supplier<String> token;

    KeycloakAdminReader(RestClient.Builder http, Supplier<String> token) {
        this.http = http.build();
        this.token = token;
    }

    /** The cause is left out on purpose: whoever logs the exception would log what Keycloak answered with it. */
    @SuppressWarnings("PMD.PreserveStackTrace")
    <T> T read(ParameterizedTypeReference<T> type, String path, Object... variables) {
        T answer;
        try {
            answer = http.get().uri(path, variables).headers(headers -> headers.setBearerAuth(token.get()))
                    .retrieve().body(type);
        } catch (RestClientException | ServiceTokenUnavailableException failure) {
            throw new IdentityEventsUnavailableException(failure.getClass().getSimpleName());
        }
        if (answer == null) {
            throw new IdentityEventsUnavailableException("EmptyAnswer");
        }
        return answer;
    }
}
