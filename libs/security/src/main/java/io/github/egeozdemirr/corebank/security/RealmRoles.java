package io.github.egeozdemirr.corebank.security;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

/** The realm roles of a Keycloak access token (ADR-0012), which become the request's authorities. */
public final class RealmRoles {

    public static final String REALM_ACCESS_CLAIM = "realm_access";
    public static final String ROLES_KEY = "roles";

    private RealmRoles() {
    }

    /** The roles in {@code realm_access.roles}; none if the claim is missing or not a list, and only the strings. */
    public static List<GrantedAuthority> of(Jwt token) {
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
