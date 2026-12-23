package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffAction;
import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Reads values that several tables hold in the same form. */
final class Rows {

    private Rows() {
    }

    static Instant instant(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    static List<UUID> ids(ResultSet row, String column) throws SQLException {
        return List.of((UUID[]) row.getArray(column).getArray());
    }

    /** Whose account it is; empty while the account's opening has not arrived. */
    static Optional<CustomerId> customer(ResultSet row) throws SQLException {
        return Optional.ofNullable(row.getObject("customer_id", UUID.class)).map(CustomerId::new);
    }

    /** Who did something and when, from two columns that are filled together or not at all. */
    static Optional<StaffAction> staffAction(ResultSet row, String staff, String when) throws SQLException {
        String by = row.getString(staff);
        if (by == null) {
            return Optional.empty();
        }
        return Optional.of(new StaffAction(new StaffId(by), instant(row, when)));
    }
}
