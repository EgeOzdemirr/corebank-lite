package io.github.egeozdemirr.corebank.audit.infrastructure.security;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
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

    static final String REALM_ACCESS_CLAIM = "realm_access";
    static final String ROLES_KEY = "roles";

    /** Reserved for work the server starts itself (ADR-0008); a token may never claim it. */
    static final String SYSTEM_PREFIX = "system:";

    /** The format the event envelope and the logs accept for an actor id. */
    private static final Pattern ACTOR_FORMAT = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    public JwtAuthenticationToken convert(Jwt token) {
        return new JwtAuthenticationToken(token, rolesOf(token), actorOf(token));
    }

    private static String actorOf(Jwt token) {
        String subject = token.getSubject();
        if (subject == null || !ACTOR_FORMAT.matcher(subject).matches() || subject.startsWith(SYSTEM_PREFIX)) {
            throw new InvalidBearerTokenException("The token's subject is not a user id");
        }
        return subject;
    }

    private static List<GrantedAuthority> rolesOf(Jwt token) {
        Map<String, Object> realmAccess = token.getClaimAsMap(REALM_ACCESS_CLAIM);
        if (realmAccess == null || !(realmAccess.get(ROLES_KEY) instanceof Collection<?> roles)) {
            return List.of();
        }
        return roles.stream()
                .filter(String.class::isInstance)
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority((String) role))
                .toList();
    }
}
