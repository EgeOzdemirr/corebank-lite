package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryDigest;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListVersionId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.StaffId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntry;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistEntryId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistReason;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistStatus;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistValidity;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

/** Reads a whitelist entry from a row of {@code sanctions_whitelist}; its note is not among the columns. */
final class WhitelistRow {

    static final String COLUMNS = """
            entry_id, account_id, list_source, list_entry_id, list_version_id, list_entry_digest, alert_id,
            reason_code, validity_days, status, proposed_by, proposed_at, decided_by, decided_at, revoked_by,
            revoked_at""";

    private WhitelistRow() {
    }

    static WhitelistEntry read(ResultSet row, int number) throws SQLException {
        MatchGroupingKey match = new MatchGroupingKey(new AccountId(row.getObject("account_id", UUID.class)),
                SanctionsSource.valueOf(row.getString("list_source")), new ListEntryId(row.getString("list_entry_id")));
        WhitelistSubject subject = new WhitelistSubject(match, new AlertId(row.getObject("alert_id", UUID.class)),
                new SanctionsListVersionId(row.getObject("list_version_id", UUID.class)),
                new ListEntryDigest(row.getString("list_entry_digest")));
        return new WhitelistEntry(new WhitelistEntryId(row.getObject("entry_id", UUID.class)), subject,
                WhitelistReason.valueOf(row.getString("reason_code")),
                new WhitelistValidity(row.getInt("validity_days")), WhitelistStatus.valueOf(row.getString("status")),
                action(row, "proposed_by", "proposed_at").orElseThrow(),
                action(row, "decided_by", "decided_at"),
                action(row, "revoked_by", "revoked_at"));
    }

    private static Optional<StaffAction> action(ResultSet row, String staff, String when) throws SQLException {
        String by = row.getString(staff);
        if (by == null) {
            return Optional.empty();
        }
        return Optional.of(new StaffAction(new StaffId(by), row.getObject(when, OffsetDateTime.class).toInstant()));
    }
}
