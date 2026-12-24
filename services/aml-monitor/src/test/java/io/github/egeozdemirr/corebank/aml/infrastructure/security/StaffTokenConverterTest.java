package io.github.egeozdemirr.corebank.aml.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** Tokens shaped as the realm issues them: neither names its client, so only the login session tells them apart. */
class StaffTokenConverterTest {

    private static final String SUBJECT = "a1000000-0000-4000-8000-000000000008";

    private final StaffTokenConverter converter = new StaffTokenConverter();

    @Test
    void aPersonsToken_carriesTheirRoles() {
        JwtAuthenticationToken person = converter.convert(token().claim("sid", "a-login-session").build());

        assertThat(person.getName()).isEqualTo(SUBJECT);
        assertThat(person.getAuthorities()).map(GrantedAuthority::getAuthority).containsExactly("AUDIT_READ");
    }

    @Test
    void aTokenWithoutALoginSession_carriesNoRole_butStillNamesItsAccount() {
        JwtAuthenticationToken machine = converter.convert(token().build());

        assertThat(machine.getName()).isEqualTo(SUBJECT);
        assertThat(machine.getAuthorities()).isEmpty();
    }

    private static Jwt.Builder token() {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject(SUBJECT)
                .claim("realm_access", Map.of("roles", List.of("AUDIT_READ")));
    }
}
