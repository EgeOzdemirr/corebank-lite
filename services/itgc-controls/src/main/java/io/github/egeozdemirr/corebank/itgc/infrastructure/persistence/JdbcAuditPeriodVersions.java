package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.AuditPeriodVersions;
import io.github.egeozdemirr.corebank.itgc.domain.control.AuditPeriod;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The audit_period_version table; the database refuses to change or remove a row (V9__audit_period.sql). */
@Repository
class JdbcAuditPeriodVersions implements AuditPeriodVersions {

    private final JdbcClient jdbc;

    JdbcAuditPeriodVersions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void addIfAbsent(AuditPeriod period, Instant registeredAt) {
        // Instances starting together may add the same version; the first one wins and the others compare with it.
        jdbc.sql("""
                        INSERT INTO audit_period_version (version, starts_on, time_zone, rationale, registered_at)
                        VALUES (:version, :startsOn, :timeZone, :rationale, :registeredAt)
                        ON CONFLICT (version) DO NOTHING""")
                .param("version", period.version())
                .param("startsOn", period.startsOn())
                .param("timeZone", period.zone().getId())
                .param("rationale", period.rationale())
                .param("registeredAt", Timestamp.from(registeredAt))
                .update();
    }

    @Override
    public Optional<AuditPeriod> find(int version) {
        return jdbc.sql("SELECT version, starts_on, time_zone, rationale FROM audit_period_version"
                        + " WHERE version = :version")
                .param("version", version)
                .query((row, rowNumber) -> period(row))
                .optional();
    }

    private static AuditPeriod period(ResultSet row) throws SQLException {
        return new AuditPeriod(row.getInt("version"), row.getObject("starts_on", LocalDate.class),
                ZoneId.of(row.getString("time_zone")), row.getString("rationale"));
    }

    /** The period of a run, joined to it; empty for a run from before there were periods. */
    static Optional<AuditPeriod> periodOf(ResultSet run) throws SQLException {
        return run.getObject("starts_on") == null ? Optional.empty() : Optional.of(period(run));
    }
}
