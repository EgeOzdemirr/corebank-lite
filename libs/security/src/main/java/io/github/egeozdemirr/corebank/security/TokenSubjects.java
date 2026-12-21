package io.github.egeozdemirr.corebank.security;

import java.util.regex.Pattern;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

/**
 * The user a Keycloak access token names (ADR-0012): its subject, which becomes the actor of what the request does.
 * A subject that is missing, is not a usable actor id, or claims a system principal (ADR-0008) is refused like an
 * invalid token (401), so no token can forge a job's actor or a log line.
 */
public final class TokenSubjects {

    /** Reserved for work the server starts itself (ADR-0008); a token may never claim it. */
    public static final String SYSTEM_PREFIX = "system:";

    /** The format the event envelope and the logs accept for an actor id. */
    private static final Pattern USER_ID_FORMAT = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    private TokenSubjects() {
    }

    /** The token's subject, if it is a user id; otherwise the token is refused. */
    public static String userIdOf(Jwt token) {
        String subject = token.getSubject();
        if (subject == null || !USER_ID_FORMAT.matcher(subject).matches() || subject.startsWith(SYSTEM_PREFIX)) {
            throw new InvalidBearerTokenException("The token's subject is not a user id");
        }
        return subject;
    }
}
