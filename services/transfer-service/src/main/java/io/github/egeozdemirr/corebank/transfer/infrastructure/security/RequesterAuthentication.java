package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import io.github.egeozdemirr.corebank.transfer.application.Requester;
import java.io.Serial;
import java.util.Collection;
import java.util.Objects;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** A validated access token, with the {@link Requester} it stands for as principal. */
public final class RequesterAuthentication extends AbstractAuthenticationToken {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Requester requester;
    private final Jwt token;

    public RequesterAuthentication(Requester requester, Jwt token, Collection<? extends GrantedAuthority> roles) {
        super(roles);
        this.requester = Objects.requireNonNull(requester, "requester");
        this.token = Objects.requireNonNull(token, "token");
        setAuthenticated(true);
    }

    @Override
    public Requester getPrincipal() {
        return requester;
    }

    @Override
    public Jwt getCredentials() {
        return token;
    }

    @Override
    public String getName() {
        return requester.user().value();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof RequesterAuthentication authentication && super.equals(authentication)
                && requester.equals(authentication.requester) && token.equals(authentication.token);
    }

    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), requester, token);
    }
}
