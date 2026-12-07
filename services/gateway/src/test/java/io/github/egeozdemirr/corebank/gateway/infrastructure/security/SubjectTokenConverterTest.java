package io.github.egeozdemirr.corebank.gateway.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class SubjectTokenConverterTest {

    private static final String USER = "a1000000-0000-4000-8000-000000000001";

    private final SubjectTokenConverter converter = new SubjectTokenConverter();

    @Test
    void namesTheAuthenticationAfterTheSubjectAndGrantsNoAuthorities() {
        AbstractAuthenticationToken authentication = converter.convert(token(USER)).block();

        assertThat(authentication).isNotNull();
        assertThat(authentication.getName()).isEqualTo(USER);
        assertThat(authentication.getAuthorities()).isEmpty();
    }

    @Test
    void refusesSubjectsThatAreNotUserIds() {
        List.of("system:approval-expiry", "with space", "x".repeat(65), "line\nbreak").forEach(subject ->
                assertThatThrownBy(() -> converter.convert(token(subject)).block())
                        .as(subject).isInstanceOf(InvalidBearerTokenException.class));
    }

    @Test
    void refusesATokenWithoutSubject() {
        Jwt withoutSubject = Jwt.withTokenValue("token").header("alg", "RS256").claim("scope", "none")
                .issuedAt(Instant.now()).build();

        assertThatThrownBy(() -> converter.convert(withoutSubject).block())
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    private static Jwt token(String subject) {
        return Jwt.withTokenValue("token").header("alg", "RS256").subject(subject).issuedAt(Instant.now()).build();
    }
}
