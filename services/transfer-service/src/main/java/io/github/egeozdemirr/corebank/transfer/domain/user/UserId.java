package io.github.egeozdemirr.corebank.transfer.domain.user;

import io.github.egeozdemirr.corebank.transfer.domain.exception.InvalidUserIdException;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A user acting on a transfer (maker or checker). Until authentication arrives (roadmap week 4) it comes from the
 * {@code X-Actor-User-Id} header; the same format is accepted then for the subject of the token.
 *
 * <p>Ids starting with {@link #SYSTEM_PREFIX} name the system itself (scheduled jobs) and are never a user: a request
 * claiming one would make its events look like the system's work (ADR-0008).
 */
public record UserId(String value) {

    /** Reserved for system principals in the event envelope's {@code actorUserId}. */
    public static final String SYSTEM_PREFIX = "system:";

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    public UserId {
        Objects.requireNonNull(value, "value");
        if (!FORMAT.matcher(value).matches() || isSystemPrincipal(value)) {
            throw new InvalidUserIdException();
        }
    }

    public static boolean isSystemPrincipal(String candidate) {
        return candidate.startsWith(SYSTEM_PREFIX);
    }

    @Override
    public String toString() {
        return value;
    }
}
