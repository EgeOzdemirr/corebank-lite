package io.github.egeozdemirr.corebank.transfer.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.transfer.application.Requester;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class RequesterTokenConverterTest {

    private static final String SUBJECT = "a1000000-0000-4000-8000-000000000001";

    private final RequesterTokenConverter converter = new RequesterTokenConverter();

    @Test
    void customerLogin_becomesAMakerWithItsCustomer() {
        UUID customerId = UUID.randomUUID();

        RequesterAuthentication authentication = converter.convert(token(SUBJECT, Map.of(
                RequesterTokenConverter.REALM_ACCESS_CLAIM,
                Map.of(RequesterTokenConverter.ROLES_KEY, List.of("TRANSFER_CREATE")),
                RequesterTokenConverter.CUSTOMER_ID_CLAIM, customerId.toString())));

        Requester requester = authentication.getPrincipal();
        assertThat(requester.user()).isEqualTo(new UserId(SUBJECT));
        assertThat(requester.customerId().value()).isEqualTo(customerId);
        assertThat(requester.reviewer()).isFalse();
        assertThat(authentication.getName()).isEqualTo(SUBJECT);
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("TRANSFER_CREATE");
    }

    @ParameterizedTest
    @ValueSource(strings = {"TRANSFER_APPROVE", "TRANSFER_REVERSE"})
    void reviewingRoles_mayReadEveryTransfer(String role) {
        Requester requester = converter.convert(token(SUBJECT, Map.of(RequesterTokenConverter.REALM_ACCESS_CLAIM,
                Map.of(RequesterTokenConverter.ROLES_KEY, List.of(role))))).getPrincipal();

        assertThat(requester.reviewer()).isTrue();
        assertThat(requester.customerId()).isNull();
    }

    @Test
    void missingOrMalformedRoles_grantNothing() {
        assertThat(converter.convert(token(SUBJECT, Map.of())).getAuthorities()).isEmpty();
        assertThat(converter.convert(token(SUBJECT, Map.of(RequesterTokenConverter.REALM_ACCESS_CLAIM,
                Map.of(RequesterTokenConverter.ROLES_KEY, "TRANSFER_APPROVE")))).getPrincipal().reviewer()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"system:approval-expiry", "user name", "maker\nforged"})
    void subjectThatIsNoUserId_isRefused(String subject) {
        assertThatThrownBy(() -> converter.convert(token(subject, Map.of())))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void tokenWithoutSubject_orWithAMalformedCustomerId_isRefused() {
        Jwt withoutSubject = Jwt.withTokenValue("token").header("alg", "RS256").claim("scope", "openid")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();

        assertThatThrownBy(() -> converter.convert(withoutSubject)).isInstanceOf(InvalidBearerTokenException.class);
        assertThatThrownBy(() -> converter.convert(token(SUBJECT,
                Map.of(RequesterTokenConverter.CUSTOMER_ID_CLAIM, "customer-1"))))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void authenticationsWithTheSameTokenAreEqual() {
        Jwt token = token(SUBJECT, Map.of());

        assertThat(converter.convert(token)).isEqualTo(converter.convert(token))
                .hasSameHashCodeAs(converter.convert(token))
                .isNotEqualTo(converter.convert(token("a1000000-0000-4000-8000-000000000003", Map.of())));
    }

    private static Jwt token(String subject, Map<String, Object> claims) {
        Instant now = Instant.now();
        return Jwt.withTokenValue("token-" + subject.hashCode())
                .header("alg", "RS256")
                .subject(subject)
                .claims(values -> values.putAll(claims))
                .issuedAt(now)
                .expiresAt(now.plusSeconds(60))
                .build();
    }
}
