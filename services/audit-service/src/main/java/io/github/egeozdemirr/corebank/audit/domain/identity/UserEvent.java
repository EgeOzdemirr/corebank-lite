package io.github.egeozdemirr.corebank.audit.domain.identity;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * A login, a refused login, a changed password or another step of an account or a client.
 *
 * @param type     the identity provider's code, such as LOGIN or CLIENT_LOGIN_ERROR
 * @param error    why it was refused, or null
 * @param clientId the client it came through, or null; withheld if there is no such client, because the field then
 *                 holds whatever was typed
 * @param actorId  the account, or null
 */
public record UserEvent(UUID id, Instant occurredAt, String type, String error, String clientId, String actorId)
        implements IdentityEvent {

    static final String CLIENT_NOT_FOUND = "client_not_found";

    /**
     * Tokens a service or a session gets by itself, every few minutes: the login they belong to is recorded. Everything
     * else is, also a type this version does not know, and every refusal.
     */
    private static final Set<String> ROUTINE = Set.of("CLIENT_LOGIN", "CODE_TO_TOKEN", "REFRESH_TOKEN");

    public UserEvent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(occurredAt, "occurredAt");
        type = SafeText.code(Objects.requireNonNull(type, "type"));
        error = SafeText.code(error);
        clientId = CLIENT_NOT_FOUND.equals(error) ? SafeText.WITHHELD : SafeText.code(clientId);
        actorId = SafeText.accountId(actorId);
    }

    @Override
    public boolean isRecorded() {
        return error != null || !ROUTINE.contains(type);
    }
}
