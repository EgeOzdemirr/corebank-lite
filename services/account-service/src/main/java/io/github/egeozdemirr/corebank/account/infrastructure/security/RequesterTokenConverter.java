package io.github.egeozdemirr.corebank.account.infrastructure.security;

import io.github.egeozdemirr.corebank.account.application.Requester;
import io.github.egeozdemirr.corebank.account.application.SystemActor;
import io.github.egeozdemirr.corebank.account.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.security.RealmRoles;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Turns a validated Keycloak access token into the {@link Requester} (ADR-0012): the subject is the actor, the realm
 * roles become authorities, and the {@code customer_id} claim marks a customer login. A token whose subject is not a
 * usable actor id, or claims a system principal, is refused like an invalid token (401).
 */
@Component
public class RequesterTokenConverter implements Converter<Jwt, RequesterAuthentication> {

    static final String CUSTOMER_ID_CLAIM = "customer_id";

    /** The format the event envelope and the logs accept for an actor id. */
    private static final Pattern ACTOR_FORMAT = Pattern.compile("^[A-Za-z0-9._:-]{1,64}$");

    @Override
    public RequesterAuthentication convert(Jwt token) {
        String actor = actorOf(token);
        List<GrantedAuthority> roles = RealmRoles.of(token);
        boolean accountAdministrator = roles.contains(new SimpleGrantedAuthority(Roles.ACCOUNT_ADMIN));
        return new RequesterAuthentication(new Requester(actor, customerOf(token), accountAdministrator), token,
                roles);
    }

    private static String actorOf(Jwt token) {
        String subject = token.getSubject();
        if (subject == null || !ACTOR_FORMAT.matcher(subject).matches()
                || subject.startsWith(SystemActor.SYSTEM_PREFIX)) {
            throw new InvalidBearerTokenException("The token's subject is not a user id");
        }
        return subject;
    }

    private static CustomerId customerOf(Jwt token) {
        String customerId = token.getClaimAsString(CUSTOMER_ID_CLAIM);
        if (customerId == null) {
            return null;
        }
        try {
            return new CustomerId(UUID.fromString(customerId));
        } catch (IllegalArgumentException exception) {
            throw new InvalidBearerTokenException("The token's customer_id is not a UUID", exception);
        }
    }
}
