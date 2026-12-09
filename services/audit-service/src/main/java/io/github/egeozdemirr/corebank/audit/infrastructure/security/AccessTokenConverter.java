package io.github.egeozdemirr.corebank.audit.infrastructure.security;

import io.github.egeozdemirr.corebank.security.RealmRoles;
import java.util.regex.Pattern;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * Turns a validated Keycloak access token into an authentication named after its subject, with the realm roles as
 * authorities (ADR-0012). A token whose subject is not a usable user id, or claims a system principal, is refused
 * like an invalid token (401).
 */
@Component
public class AccessTokenConverter implements Converter<Jwt, JwtAuthenticationToken> {

    /** Reserved for work the server starts itself (ADR-0008); a token may never claim it. */
    static final String SYSTEM_PREFIX = "system:";

    /** The format the event envelope and the logs accept for an actor id. */
    private static final Pattern ACTOR_FORMAT = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    public JwtAuthenticationToken convert(Jwt token) {
        return new JwtAuthenticationToken(token, RealmRoles.of(token), actorOf(token));
    }

    private static String actorOf(Jwt token) {
        String subject = token.getSubject();
        if (subject == null || !ACTOR_FORMAT.matcher(subject).matches() || subject.startsWith(SYSTEM_PREFIX)) {
            throw new InvalidBearerTokenException("The token's subject is not a user id");
        }
        return subject;
    }
}
