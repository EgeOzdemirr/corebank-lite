package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import java.net.URI;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * GitHub's REST API, read with a token that opens one repository and changes nothing (ADR-0033).
 *
 * @param apiUri         such as https://api.github.com
 * @param token          empty if none is configured; ITGC-CM-01 then gives no verdict
 * @param requestTimeout longest wait to connect and to answer one request
 * @param maxRetries     how often a request GitHub failed to answer is sent again
 * @param retryDelay     time before each of these
 * @param pageSize       entries asked for at a time; GitHub gives 100 at most
 * @param anonymousLimit requests an hour GitHub allows without a token; an answer that names no more did not count ours
 * @param warnBefore     how long before the token expires its replacement is asked for
 */
@ConfigurationProperties("corebank.itgc.github")
record GitHubProperties(URI apiUri, String token, Duration requestTimeout, int maxRetries, Duration retryDelay,
                        int pageSize, int anonymousLimit, Duration warnBefore) {

    GitHubProperties {
        Objects.requireNonNull(apiUri, "apiUri");
        Objects.requireNonNull(requestTimeout, "requestTimeout");
        Objects.requireNonNull(retryDelay, "retryDelay");
        Objects.requireNonNull(warnBefore, "warnBefore");
        token = token == null ? "" : token.strip();
        if (pageSize <= 0) {
            throw new IllegalArgumentException("corebank.itgc.github.page-size must be positive");
        }
    }

    /** Never the token. */
    @Override
    public String toString() {
        return "GitHubProperties[apiUri=" + apiUri + ", token=" + (token.isEmpty() ? "none" : "***") + "]";
    }
}
