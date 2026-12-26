package io.github.egeozdemirr.corebank.audit.domain.identity;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** What of the identity provider's events is recorded, and that nothing somebody typed is (ADR-0035). */
class IdentityEventsTest {

    private static final Instant AT = Instant.parse("2026-12-27T09:00:00Z");
    private static final String ACCOUNT = "a1000000-0000-4000-8000-000000000008";

    @ParameterizedTest
    @ValueSource(strings = {"LOGIN", "LOGOUT", "UPDATE_PASSWORD", "A_TYPE_OF_A_LATER_VERSION"})
    void whatAPersonDoes_isRecorded(String type) {
        assertThat(userEvent(type, null, "corebank-panel", ACCOUNT).isRecorded()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"CLIENT_LOGIN", "CODE_TO_TOKEN", "REFRESH_TOKEN"})
    void routineTokens_areNotRecorded_unlessTheyWereRefused(String type) {
        assertThat(userEvent(type, null, "transfer-service", ACCOUNT).isRecorded()).isFalse();
        assertThat(userEvent(type, "invalid_token", "transfer-service", ACCOUNT).isRecorded()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"CLIENT_LOGIN_ERROR, invalid_client_credentials", "LOGIN_ERROR, invalid_user_credentials"})
    void refusedLogins_areRecorded(String type, String error) {
        UserEvent refused = userEvent(type, error, "itgc-controls", null);

        assertThat(refused.isRecorded()).isTrue();
        assertThat(refused.clientId()).isEqualTo("itgc-controls");
    }

    /** Keycloak then repeats what was typed, which can be anything, also a name that looks like a client's. */
    @Test
    void theNameOfAnUnknownClient_isWithheld() {
        assertThat(userEvent("CLIENT_LOGIN_ERROR", "client_not_found", "ayse.yilmaz", null).clientId())
                .isEqualTo("withheld");
    }

    @Test
    void whateverDoesNotLookLikeACodeOrAnId_isWithheld() {
        UserEvent user = userEvent("LOGIN ayse@example.com", "Ayşe is unknown", "somebody@example.com",
                "f:directory:ayse.yilmaz");
        AdministrationEvent administration = new AdministrationEvent(UUID.randomUUID(), AT, "CREATE", "USER",
                "users/ayse@example.com", Arrays.asList("AUDIT_READ", "role of Ayşe", null), "ayse", ACCOUNT);

        assertThat(List.of(user.type(), user.error(), user.clientId(), user.actorId())).containsOnly("withheld");
        assertThat(administration.resourcePath()).isEqualTo("withheld");
        assertThat(administration.roles()).containsExactly("AUDIT_READ", "withheld", "withheld");
        assertThat(administration.actorId()).isEqualTo("withheld");
        assertThat(administration.actorRealmId()).isEqualTo(ACCOUNT);
        assertThat(administration.isRecorded()).isTrue();
    }

    private static UserEvent userEvent(String type, String error, String clientId, String actorId) {
        return new UserEvent(UUID.randomUUID(), AT, type, error, clientId, actorId);
    }
}
