package io.github.egeozdemirr.corebank.audit.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.security.RealmRoles;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class AccessTokenConverterTest {

    private static final String AUDITOR = "a1000000-0000-4000-8000-000000000008";

    private final AccessTokenConverter converter = new AccessTokenConverter();

    @Test
    void subjectNamesTheAuthentication_andRealmRolesBecomeAuthorities() {
        JwtAuthenticationToken authentication = converter.convert(token(AUDITOR, Map.of(
                RealmRoles.REALM_ACCESS_CLAIM,
                Map.of(RealmRoles.ROLES_KEY, List.of("AUDIT_READ", "default-roles")))));

        assertThat(authentication.getName()).isEqualTo(AUDITOR);
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("AUDIT_READ", "default-roles");
    }

    @Test
    void missingOrMalformedRoles_grantNothing() {
        assertThat(converter.convert(token(AUDITOR, Map.of())).getAuthorities()).isEmpty();
        assertThat(converter.convert(token(AUDITOR, Map.of(RealmRoles.REALM_ACCESS_CLAIM,
                Map.of(RealmRoles.ROLES_KEY, "AUDIT_READ")))).getAuthorities()).isEmpty();
    }

    @Test
    void systemSubject_isRefused() {
        assertThatThrownBy(() -> converter.convert(token(AccessTokenConverter.SYSTEM_PREFIX + "audit", Map.of())))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void subjectThatIsNoUsableActorId_isRefused() {
        assertThatThrownBy(() -> converter.convert(token("user name\nforged log line", Map.of())))
                .isInstanceOf(InvalidBearerTokenException.class);
        Jwt withoutSubject = Jwt.withTokenValue("token").header("alg", "RS256").claim("scope", "openid")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        assertThatThrownBy(() -> converter.convert(withoutSubject)).isInstanceOf(InvalidBearerTokenException.class);
    }

    private static Jwt token(String subject, Map<String, Object> claims) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject(subject)
                .claims(values -> values.putAll(claims))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();
    }
}
