package io.github.egeozdemirr.corebank.itgc.infrastructure.github;

import io.github.egeozdemirr.corebank.itgc.application.SourceToken;
import io.github.egeozdemirr.corebank.itgc.domain.control.SourceUnavailableException;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import io.github.egeozdemirr.corebank.itgc.domain.control.TokenHealth;
import io.github.egeozdemirr.corebank.itgc.domain.control.UnavailableReason;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.http.HttpHeaders;

/**
 * The control's token and what GitHub's answers say about it. The repository is public, so GitHub answers without a
 * token too: a 200 proves nothing. That the token counted shows only in the request limit, and until when it works in a
 * header of its own.
 */
class GitHubToken implements SourceToken {

    static final String LIMIT_HEADER = "x-ratelimit-limit";
    static final String EXPIRY_HEADER = "github-authentication-token-expiration";
    private static final Subject GITHUB = new Subject("github", "GitHub");
    /** GitHub writes "2027-03-25 09:30:00 UTC" or "2027-03-25 09:30:00 +0300". */
    private static final DateTimeFormatter EXPIRY =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss [XX][z]", Locale.ROOT);

    private final GitHubProperties properties;
    private final Clock clock;
    private final AtomicReference<Instant> expiresAt = new AtomicReference<>();

    GitHubToken(GitHubProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    String value() {
        if (properties.token().isEmpty()) {
            throw new SourceUnavailableException(UnavailableReason.NO_TOKEN);
        }
        return properties.token();
    }

    /** Takes an answer only if it was given to the token, and notes until when the token works. */
    void verify(HttpHeaders answer) {
        expiresAt.set(Optional.ofNullable(answer.getFirst(EXPIRY_HEADER)).map(GitHubToken::parsed).orElse(null));
        if (expired()) {
            throw new SourceUnavailableException(UnavailableReason.TOKEN_EXPIRED);
        }
        if (limitIn(answer) <= properties.anonymousLimit()) {
            throw new SourceUnavailableException(UnavailableReason.TOKEN_NOT_COUNTED);
        }
    }

    boolean expired() {
        Instant expiry = expiresAt.get();
        return expiry != null && !expiry.isAfter(clock.instant());
    }

    @Override
    public TokenHealth health() {
        return new TokenHealth(GITHUB, Optional.ofNullable(expiresAt.get()));
    }

    private static Instant parsed(String expiry) {
        try {
            return ZonedDateTime.parse(expiry.strip(), EXPIRY).toInstant();
        } catch (DateTimeException unknownForm) {
            throw new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER, unknownForm);
        }
    }

    /** An answer without the limit cannot show that the token counted. */
    private static int limitIn(HttpHeaders answer) {
        try {
            return Integer.parseInt(Optional.ofNullable(answer.getFirst(LIMIT_HEADER)).orElse("0"));
        } catch (NumberFormatException notANumber) {
            throw new SourceUnavailableException(UnavailableReason.UNEXPECTED_ANSWER, notANumber);
        }
    }
}
