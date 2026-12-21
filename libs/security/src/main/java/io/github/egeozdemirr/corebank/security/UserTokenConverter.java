package io.github.egeozdemirr.corebank.security;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * Turns a validated access token into an authentication named after its user ({@link TokenSubjects}), with the realm
 * roles as authorities ({@link RealmRoles}). For a service whose endpoints need only who is asking and their roles;
 * a service that reads more from the token (a customer id, a third party's client) keeps a converter of its own and
 * takes the user from {@link TokenSubjects}.
 */
public final class UserTokenConverter implements Converter<Jwt, JwtAuthenticationToken> {

    @Override
    public JwtAuthenticationToken convert(Jwt token) {
        return new JwtAuthenticationToken(token, RealmRoles.of(token), TokenSubjects.userIdOf(token));
    }
}
