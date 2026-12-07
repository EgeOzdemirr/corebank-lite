package io.github.egeozdemirr.corebank.gateway.infrastructure.security;

import java.util.List;
import java.util.regex.Pattern;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * Turns a validated access token into an authentication named after its subject, the key of the rate limit
 * (ADR-0015). Roles are not read: each service decides what its endpoints need (ADR-0012). A subject that is not a
 * usable user id, or claims a system principal, is refused like an invalid token (401), as the services do.
 */
@Component
public class SubjectTokenConverter implements Converter<Jwt, Mono<AbstractAuthenticationToken>> {

    /** Reserved for work the server starts itself (ADR-0008); a token may never claim it. */
    static final String SYSTEM_PREFIX = "system:";

    /** The format the services accept for an actor id. */
    private static final Pattern SUBJECT_FORMAT = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    public Mono<AbstractAuthenticationToken> convert(Jwt token) {
        String subject = token.getSubject();
        if (subject == null || !SUBJECT_FORMAT.matcher(subject).matches() || subject.startsWith(SYSTEM_PREFIX)) {
            return Mono.error(new InvalidBearerTokenException("The token's subject is not a user id"));
        }
        return Mono.just(new JwtAuthenticationToken(token, List.of(), subject));
    }
}
