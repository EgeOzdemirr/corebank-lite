package io.github.egeozdemirr.corebank.itgc.infrastructure.source;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import io.github.egeozdemirr.corebank.security.ServiceTokenUnavailableException;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * GET requests, with this service's own token, to a system the controls test. Whatever keeps an answer from being read
 * ends the control without a verdict; exception messages, which can quote the system's answer, are never logged here.
 */
public final class SourceReader {

    private final RestClient http;
    private final Supplier<String> token;

    public SourceReader(RestClient.Builder http, Supplier<String> token) {
        this.http = http.build();
        this.token = token;
    }

    /** A reader that waits no longer than the timeout to connect, nor for one answer. */
    public static SourceReader of(URI address, Duration requestTimeout, Supplier<String> token) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(requestTimeout);
        requestFactory.setReadTimeout(requestTimeout);
        return new SourceReader(
                RestClient.builder().baseUrl(address.toString()).requestFactory(requestFactory), token);
    }

    /** The answer, or empty if what the path names no longer exists. */
    public <T> Optional<T> read(ParameterizedTypeReference<T> type, String path, Object... variables) {
        try {
            return Optional.of(request(type, path, variables));
        } catch (HttpClientErrorException.NotFound gone) {
            return Optional.empty();
        } catch (RestClientException failure) {
            throw new SourceUnavailableException(reasonFor(failure), failure);
        } catch (ServiceTokenUnavailableException noToken) {
            throw new SourceUnavailableException(UnavailableReason.NO_TOKEN, noToken);
        }
    }

    private <T> T request(ParameterizedTypeReference<T> type, String path, Object... variables) {
        T answer = http.get().uri(path, variables)
                .headers(headers -> headers.setBearerAuth(token.get()))
                .retrieve().body(type);
        if (answer == null) {
            throw new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER);
        }
        return answer;
    }

    private static UnavailableReason reasonFor(RestClientException failure) {
        return switch (failure) {
            case HttpClientErrorException.Unauthorized noLogin -> UnavailableReason.ACCESS_REFUSED;
            case HttpClientErrorException.Forbidden noRight -> UnavailableReason.ACCESS_REFUSED;
            case ResourceAccessException unreachable -> UnavailableReason.NO_ANSWER;
            default -> UnavailableReason.UNEXPECTED_ANSWER;
        };
    }
}
