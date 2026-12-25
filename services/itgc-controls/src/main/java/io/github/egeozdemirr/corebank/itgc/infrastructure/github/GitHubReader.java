package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.util.ArrayList;
import java.util.List;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.core.retry.RetryException;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * GET requests to one repository of GitHub's REST API. Whatever keeps an answer from being read whole ends the control
 * without a verdict; exception messages, which can quote GitHub's answer, are never logged here.
 */
class GitHubReader {

    private static final String NEXT_PAGE = "rel=\"next\"";

    private final RestClient http;
    private final RetryTemplate retries;
    private final GitHubToken token;
    private final int pageSize;

    GitHubReader(RestClient http, RetryTemplate retries, GitHubToken token, int pageSize) {
        this.http = http;
        this.retries = retries;
        this.token = token;
        this.pageSize = pageSize;
    }

    /** Every page of a list, as long as GitHub names a next one. */
    <T> List<T> pages(ParameterizedTypeReference<T> type, String path, Object... variables) {
        List<T> pages = new ArrayList<>();
        String separator = path.contains("?") ? "&" : "?";
        boolean more = true;
        while (more) {
            ResponseEntity<T> answer = answer(type,
                    path + separator + "per_page=" + pageSize + "&page=" + (pages.size() + 1), variables);
            pages.add(answer.getBody());
            more = answer.getHeaders().getOrEmpty(HttpHeaders.LINK).stream().anyMatch(link -> link.contains(NEXT_PAGE));
        }
        return pages;
    }

    private <T> ResponseEntity<T> answer(ParameterizedTypeReference<T> type, String path, Object... variables) {
        String bearer = token.value();
        ResponseEntity<T> answer;
        try {
            answer = retries.execute(() -> http.get().uri(path, variables)
                    .headers(headers -> headers.setBearerAuth(bearer)).retrieve().toEntity(type));
        } catch (RetryException failure) {
            throw new SourceUnavailableException(reasonFor(failure.getCause()), failure);
        }
        token.verify(answer.getHeaders());
        if (answer.getBody() == null) {
            throw new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER);
        }
        return answer;
    }

    private UnavailableReason reasonFor(Throwable failure) {
        return switch (failure) {
            case HttpClientErrorException.Unauthorized refused when token.expired() -> UnavailableReason.TOKEN_EXPIRED;
            case HttpClientErrorException.Unauthorized refused -> UnavailableReason.ACCESS_REFUSED;
            case HttpClientErrorException.Forbidden noRight -> UnavailableReason.ACCESS_REFUSED;
            case HttpClientErrorException.NotFound hidden -> UnavailableReason.ACCESS_REFUSED;
            case ResourceAccessException unreachable -> UnavailableReason.NO_ANSWER;
            case null, default -> UnavailableReason.UNEXPECTED_ANSWER;
        };
    }
}
