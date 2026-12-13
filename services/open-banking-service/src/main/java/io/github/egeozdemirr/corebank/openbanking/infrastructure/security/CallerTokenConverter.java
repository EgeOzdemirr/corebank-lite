package io.github.egeozdemirr.corebank.openbanking.infrastructure.security;

import io.github.egeozdemirr.corebank.openbanking.application.Caller;
import io.github.egeozdemirr.corebank.openbanking.application.CustomerLogin;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidConsentException;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.security.RealmRoles;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

/**
 * Turns a validated access token into the {@link Caller} of the open banking API (ADR-0026). A token with
 * {@code customer_id} is a customer's login, named by that claim and its subject, and gets
 * {@link Authorities#CUSTOMER}; a token with the realm role
 * {@code OB_TPP} is a third party, named by the client the token was issued to ({@code azp}). Any other valid token is
 * neither and reaches no endpoint. A token naming a {@code system:} subject (ADR-0008) or an unusable customer or
 * client id is refused like an invalid token (401).
 */
@Component
class CallerTokenConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    static final String CUSTOMER_ID_CLAIM = "customer_id";
    /** The client the token was issued to: for a third party's client credentials token, the third party itself. */
    static final String AUTHORIZED_PARTY_CLAIM = "azp";
    private static final String SYSTEM_PREFIX = "system:";

    @Override
    public AbstractAuthenticationToken convert(Jwt token) {
        String subject = token.getSubject();
        if (subject == null || subject.startsWith(SYSTEM_PREFIX)) {
            throw new InvalidBearerTokenException("The token's subject is not a user id");
        }
        List<GrantedAuthority> authorities = new ArrayList<>(RealmRoles.of(token));
        Caller caller = callerOf(token, subject, authorities);
        return UsernamePasswordAuthenticationToken.authenticated(caller, token, authorities);
    }

    private static Caller callerOf(Jwt token, String subject, List<GrantedAuthority> authorities) {
        String customerId = token.getClaimAsString(CUSTOMER_ID_CLAIM);
        if (customerId != null) {
            authorities.add(new SimpleGrantedAuthority(Authorities.CUSTOMER));
            return Caller.ofCustomer(new CustomerLogin(customer(customerId), user(subject)));
        }
        boolean thirdParty = authorities.stream().anyMatch(role -> Authorities.OB_TPP.equals(role.getAuthority()));
        if (thirdParty) {
            return Caller.ofTpp(tpp(token.getClaimAsString(AUTHORIZED_PARTY_CLAIM)));
        }
        return Caller.NEITHER;
    }

    private static CustomerId customer(String customerId) {
        try {
            return new CustomerId(UUID.fromString(customerId));
        } catch (IllegalArgumentException invalid) {
            throw new InvalidBearerTokenException("The token's customer_id is not a UUID", invalid);
        }
    }

    /** The login becomes the maker of a payment's transfer (ADR-0026), so it must be a usable user id. */
    private static CustomerUserId user(String subject) {
        try {
            return new CustomerUserId(subject);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidBearerTokenException("The token's subject is not a usable user id", invalid);
        }
    }

    private static TppClientId tpp(String clientId) {
        if (clientId == null) {
            throw new InvalidBearerTokenException("The third party's token names no client");
        }
        try {
            return new TppClientId(clientId);
        } catch (InvalidConsentException invalid) {
            throw new InvalidBearerTokenException("The third party's client id is not usable", invalid);
        }
    }
}
