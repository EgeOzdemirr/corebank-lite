package io.github.egeozdemirr.corebank.account.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.account.application.Requester;
import io.github.egeozdemirr.corebank.security.RealmRoles;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

class RequesterTokenConverterTest {

    private static final String SUBJECT = "a1000000-0000-4000-8000-000000000006";

    private final RequesterTokenConverter converter = new RequesterTokenConverter();

    @Test
    void subjectBecomesTheActor_andRealmRolesBecomeAuthorities() {
        RequesterAuthentication authentication = converter.convert(token(SUBJECT, Map.of(
                RealmRoles.REALM_ACCESS_CLAIM,
                Map.of(RealmRoles.ROLES_KEY, List.of("ACCOUNT_ADMIN", "default-roles")))));

        Requester requester = (Requester) authentication.getPrincipal();
        assertThat(requester.actorUserId()).isEqualTo(SUBJECT);
        assertThat(requester.accountAdministrator()).isTrue();
        assertThat(requester.customerId()).isNull();
        assertThat(authentication.getName()).isEqualTo(SUBJECT);
        assertThat(authentication.isAuthenticated()).isTrue();
        assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ACCOUNT_ADMIN", "default-roles");
    }

    @Test
    void customerIdClaim_marksACustomerLogin() {
        UUID customerId = UUID.randomUUID();

        Requester requester = (Requester) converter.convert(token(SUBJECT,
                Map.of(RequesterTokenConverter.CUSTOMER_ID_CLAIM, customerId.toString()))).getPrincipal();

        assertThat(requester.customerId().value()).isEqualTo(customerId);
        assertThat(requester.accountAdministrator()).isFalse();
    }

    @Test
    void missingOrMalformedRoles_grantNothing() {
        assertThat(converter.convert(token(SUBJECT, Map.of())).getAuthorities()).isEmpty();
        assertThat(converter.convert(token(SUBJECT, Map.of(RealmRoles.REALM_ACCESS_CLAIM,
                Map.of(RealmRoles.ROLES_KEY, "ACCOUNT_ADMIN")))).getAuthorities()).isEmpty();
    }

    @Test
    void systemSubject_isRefused_soOnlyTheServerCanActAsTheSystem() {
        assertThatThrownBy(() -> converter.convert(token("system:outbox-cleanup", Map.of())))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void subjectThatIsNoUsableActorId_isRefused() {
        assertThatThrownBy(() -> converter.convert(token("user name\nforged log line", Map.of())))
                .isInstanceOf(InvalidBearerTokenException.class);
        assertThatThrownBy(() -> converter.convert(token("x".repeat(65), Map.of())))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void customerIdThatIsNoUuid_isRefused() {
        assertThatThrownBy(() -> converter.convert(token(SUBJECT,
                Map.of(RequesterTokenConverter.CUSTOMER_ID_CLAIM, "customer-1"))))
                .isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void tokenWithoutSubject_isRefused() {
        Jwt withoutSubject = Jwt.withTokenValue("token").header("alg", "RS256").claim("scope", "openid")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();

        assertThatThrownBy(() -> converter.convert(withoutSubject)).isInstanceOf(InvalidBearerTokenException.class);
    }

    @Test
    void authenticationsWithTheSameTokenAreEqual() {
        Jwt token = token(SUBJECT, Map.of());

        assertThat(converter.convert(token)).isEqualTo(converter.convert(token))
                .hasSameHashCodeAs(converter.convert(token))
                .isNotEqualTo(converter.convert(token("a1000000-0000-4000-8000-000000000001", Map.of())));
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
