package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.domain.account.CustomerId;
import io.github.egeozdemirr.corebank.transfer.domain.exception.InvalidUserIdException;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Turns a validated Keycloak access token into the {@link Requester} (ADR-0012): the subject is the user, the realm
 * roles become authorities, and the {@code customer_id} claim marks a customer login. A token whose subject is not a
 * valid {@link UserId}, which includes every {@code system:} principal (ADR-0008), is refused like an invalid token
 * (401).
 */
@Component
public class RequesterTokenConverter implements Converter<Jwt, RequesterAuthentication> {

    static final String REALM_ACCESS_CLAIM = "realm_access";
    static final String ROLES_KEY = "roles";
    static final String CUSTOMER_ID_CLAIM = "customer_id";

    @Override
    public RequesterAuthentication convert(Jwt token) {
        List<GrantedAuthority> roles = rolesOf(token);
        boolean reviewer = roles.stream().map(GrantedAuthority::getAuthority).anyMatch(Roles.REVIEWERS::contains);
        return new RequesterAuthentication(new Requester(userOf(token), customerOf(token), reviewer), token, roles);
    }

    private static UserId userOf(Jwt token) {
        String subject = token.getSubject();
        if (subject == null) {
            throw new InvalidBearerTokenException("The token has no subject");
        }
        try {
            return new UserId(subject);
        } catch (InvalidUserIdException invalid) {
            throw new InvalidBearerTokenException("The token's subject is not a user id", invalid);
        }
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
