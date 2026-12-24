package io.github.egeozdemirr.corebank.aml.infrastructure.detection;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistApproval;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.CheckedEvents;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.InvalidEventException;
import io.github.egeozdemirr.corebank.aml.infrastructure.messaging.JsonFields;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import io.github.egeozdemirr.corebank.contracts.events.aml.AmlWhitelistEntryChangedPayloadV1.Status;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the approval, if any, from a match's latest state on the whitelist topic (ADR-0031). A revoked entry still
 * covers what occurred before its revocation; a proposed or rejected one covers nothing. A state that cannot be read
 * covers nothing either: the match raises its alert, which is the safe way to be wrong, and an ERROR line says so.
 */
final class WhitelistReader {

    private static final Logger LOG = LoggerFactory.getLogger(WhitelistReader.class);
    private static final EventCatalog DEFINITION = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1;

    private final JsonMapper jsonMapper;

    WhitelistReader(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    Optional<WhitelistApproval> read(byte @Nullable [] state) {
        return read(state, WhitelistReader::approval);
    }

    /** The entry a state says is approved; none if it was not approved or was revoked since. */
    Optional<WhitelistEntryId> readApprovedEntry(byte @Nullable [] state) {
        return read(state, payload -> Optional.of(payload)
                .filter(entry -> statusOf(entry) == Status.APPROVED)
                .map(WhitelistReader::entryIdOf));
    }

    private <T> Optional<T> read(byte @Nullable [] state, Function<JsonNode, Optional<T>> translation) {
        if (state == null) {
            return Optional.empty();
        }
        try {
            return translation.apply(JsonFields.object(
                    CheckedEvents.read(jsonMapper, new String(state, StandardCharsets.UTF_8), DEFINITION), "payload"));
        } catch (InvalidEventException unreadable) {
            LOG.error("A whitelist entry's state cannot be read ({}); its match raises alerts", unreadable.errorType());
            return Optional.empty();
        }
    }

    private static Optional<WhitelistApproval> approval(JsonNode payload) {
        return switch (statusOf(payload)) {
            case PROPOSED, REJECTED -> Optional.empty();
            case APPROVED, REVOKED -> Optional.of(new WhitelistApproval(entryIdOf(payload),
                    JsonFields.parsed(payload, "decidedBy", StaffId::new),
                    JsonFields.parsed(payload, "listEntryDigest", ListEntryDigest::new),
                    JsonFields.instant(payload, "decidedAt"), JsonFields.instant(payload, "endsAt")));
        };
    }

    private static Status statusOf(JsonNode payload) {
        return JsonFields.parsed(payload, "status", Status::valueOf);
    }

    private static WhitelistEntryId entryIdOf(JsonNode payload) {
        return new WhitelistEntryId(JsonFields.uuid(payload, "whitelistEntryId"));
    }
}
