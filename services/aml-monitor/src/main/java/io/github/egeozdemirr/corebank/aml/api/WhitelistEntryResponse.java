package io.github.egeozdemirr.corebank.aml.api;

import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A whitelist entry with who did what to it and when; ids and codes only. Its note is opened separately. */
public record WhitelistEntryResponse(UUID whitelistEntryId, UUID accountId, String listSource, String listEntryId,
                                     UUID listVersionId, UUID alertId, WhitelistReason reasonCode, int validityDays,
                                     WhitelistStatus status, String proposedBy, Instant proposedAt,
                                     @Nullable String decidedBy, @Nullable Instant decidedAt,
                                     @Nullable String revokedBy, @Nullable Instant revokedAt,
                                     @Nullable Instant endsAt) {

    static WhitelistEntryResponse from(WhitelistEntry entry) {
        WhitelistSubject subject = entry.subject();
        StaffAction decided = entry.decided().orElse(null);
        StaffAction revoked = entry.revoked().orElse(null);
        return new WhitelistEntryResponse(entry.id().value(), subject.match().account().value(),
                subject.match().source().name(), subject.match().entry().value(), subject.listVersion().value(),
                subject.alert().value(), entry.reason(), entry.validity().days(), entry.status(),
                entry.proposed().by().value(), entry.proposed().at(), by(decided), at(decided), by(revoked),
                at(revoked), entry.endsAt().orElse(null));
    }

    private static @Nullable String by(@Nullable StaffAction action) {
        return action == null ? null : action.by().value();
    }

    private static @Nullable Instant at(@Nullable StaffAction action) {
        return action == null ? null : action.at();
    }
}
