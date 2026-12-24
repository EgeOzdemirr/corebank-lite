package io.github.egeozdemirr.corebank.aml.infrastructure.security;

import io.github.egeozdemirr.corebank.security.UserTokenConverter;
import java.util.List;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Only a person holds a role in this service (ADR-0033): notes and the keys of evidence packs are opened by somebody
 * who answers for the reason they give, never by a machine. A token without a login session, which is what a service
 * account gets, therefore carries no role here, whatever roles its account holds, and every endpoint refuses it.
 *
 * <p>The session is what is asked for because a person's token always names one. The claims that would name a service
 * account ({@code client_id}, a user name) come from an optional scope and are missing from the tokens of the clients
 * in the realm file, so a check for them would let exactly those pass.
 */
final class StaffTokenConverter implements Converter<Jwt, JwtAuthenticationToken> {

    private static final String LOGIN_SESSION = "sid";

    private final UserTokenConverter users = new UserTokenConverter();

    @Override
    public JwtAuthenticationToken convert(Jwt token) {
        JwtAuthenticationToken user = users.convert(token);
        return token.hasClaim(LOGIN_SESSION) ? user : new JwtAuthenticationToken(token, List.of(), user.getName());
    }
}
