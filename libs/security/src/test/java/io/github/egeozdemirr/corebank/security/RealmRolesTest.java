package io.github.egeozdemirr.corebank.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;

class RealmRolesTest {

    @Test
    void rolesOfTheRealm_becomeAuthorities() {
        Jwt token = token(Map.of(RealmRoles.REALM_ACCESS_CLAIM,
                Map.of(RealmRoles.ROLES_KEY, List.of("ACCOUNT_ADMIN", "AUDIT_READ"))));

        assertThat(RealmRoles.of(token)).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ACCOUNT_ADMIN", "AUDIT_READ");
    }

    @Test
    void tokenWithoutRealmAccess_hasNoRoles() {
        assertThat(RealmRoles.of(token(Map.of("scope", "profile")))).isEmpty();
    }

    @Test
    void rolesThatAreNotAList_areIgnored() {
        Jwt token = token(Map.of(RealmRoles.REALM_ACCESS_CLAIM, Map.of(RealmRoles.ROLES_KEY, "ACCOUNT_ADMIN")));

        assertThat(RealmRoles.of(token)).isEmpty();
    }

    @Test
    void entriesThatAreNotStrings_areIgnored() {
        Jwt token = token(Map.of(RealmRoles.REALM_ACCESS_CLAIM,
                Map.of(RealmRoles.ROLES_KEY, List.of(1, "AUDIT_READ"))));

        assertThat(RealmRoles.of(token)).extracting(GrantedAuthority::getAuthority).containsExactly("AUDIT_READ");
    }

    private static Jwt token(Map<String, Object> claims) {
        Jwt.Builder builder = Jwt.withTokenValue("token").header("alg", "RS256").subject("user-1")
                .issuedAt(Instant.EPOCH).expiresAt(Instant.EPOCH.plusSeconds(60));
        claims.forEach(builder::claim);
        return builder.build();
    }
}
