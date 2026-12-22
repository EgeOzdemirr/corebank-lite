package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListInForce;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import io.github.egeozdemirr.corebank.aml.infrastructure.sanctions.ShippedLists;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

/** Whitelist proposals about the first entry of the first shipped list, by one analyst, for one supervisor. */
public final class TestWhitelist {

    public static final StaffId ANALYST = new StaffId("aml-analyst-1");
    public static final StaffId SUPERVISOR = new StaffId("aml-supervisor-1");
    public static final Instant PROPOSED_AT = Instant.parse("2026-12-21T08:00:00Z");
    public static final int VALIDITY_DAYS = 90;
    public static final String NOTE = "Passport shows another year of birth than the listed person's.";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final ListInForce LIST = ShippedLists.inForce().getFirst();
    private static final SanctionsListEntry LISTED = LIST.list().entries().getFirst();

    private TestWhitelist() {
    }

    public static SanctionsListEntry listedEntry() {
        return LISTED;
    }

    public static WhitelistSubject subject() {
        return subject(new AccountId(UUID.randomUUID()), ListEntryDigest.of(LISTED));
    }

    public static WhitelistSubject subject(AccountId account, ListEntryDigest digest) {
        return new WhitelistSubject(new MatchGroupingKey(account, LIST.version().source(), LISTED.entryId()),
                new AlertId(UUID.randomUUID()), LIST.version().versionId(), digest);
    }

    public static WhitelistEntry proposed() {
        return proposed(subject());
    }

    public static WhitelistEntry proposed(WhitelistSubject subject) {
        return WhitelistEntry.propose(new WhitelistEntryId(UUID.randomUUID()), subject,
                WhitelistReason.DIFFERENT_BIRTH_DATE, new WhitelistValidity(VALIDITY_DAYS),
                new StaffAction(ANALYST, PROPOSED_AT));
    }

    /** The entry's state as the outbox publishes it (EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1). */
    public static String changedEvent(WhitelistEntry entry) {
        EventCatalog definition = EventCatalog.AML_WHITELIST_ENTRY_CHANGED_V1;
        WhitelistSubject subject = entry.subject();
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("whitelistEntryId", entry.id().toString());
        payload.put("groupingKey", subject.match().toString());
        payload.put("accountId", subject.match().account().toString());
        payload.put("listSource", subject.match().source().name());
        payload.put("listEntryId", subject.match().entry().value());
        payload.put("listVersionId", subject.listVersion().toString());
        payload.put("listEntryDigest", subject.listedEntry().hex());
        payload.put("alertId", subject.alert().toString());
        payload.put("status", entry.status().name());
        payload.put("reasonCode", entry.reason().name());
        payload.put("validityDays", entry.validity().days());
        payload.put("proposedBy", entry.proposed().by().value());
        payload.put("proposedAt", entry.proposed().at().toString());
        payload.put("decidedBy", entry.decided().map(action -> action.by().value()).orElse(null));
        payload.put("decidedAt", entry.decided().map(action -> action.at().toString()).orElse(null));
        payload.put("revokedBy", entry.revoked().map(action -> action.by().value()).orElse(null));
        payload.put("revokedAt", entry.revoked().map(action -> action.at().toString()).orElse(null));
        payload.put("endsAt", entry.endsAt().map(Instant::toString).orElse(null));
        return JSON.writeValueAsString(Map.of("eventId", UUID.randomUUID().toString(),
                "eventType", definition.eventType(), "schemaVersion", definition.schemaVersion(),
                "occurredAt", entry.latestAction().at().toString(), "correlationId", "correlation-1",
                "actorUserId", entry.latestAction().by().value(), "payload", payload));
    }

    public static StaffAction bySupervisor(Instant at) {
        return new StaffAction(SUPERVISOR, at);
    }
}
