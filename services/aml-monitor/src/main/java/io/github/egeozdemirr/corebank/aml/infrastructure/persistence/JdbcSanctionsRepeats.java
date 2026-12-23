package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.SanctionsRepeats;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.MatchGroupingKey;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Finds the alerts and the case of one sanctions match by its grouping key (V6, V9). */
@Repository
class JdbcSanctionsRepeats implements SanctionsRepeats {

    /** Held until the transaction ends; two keys that share a hash only wait for each other. */
    private static final String LOCK = "SELECT pg_advisory_xact_lock(hashtextextended(:match, 0))";
    private static final String OUTSIDE_CASES = """
            SELECT alert.alert_id FROM aml_alert_sanctions_match matched JOIN aml_alert alert USING (alert_id)
             WHERE matched.grouping_key = :match
               AND NOT EXISTS (SELECT 1 FROM aml_case_alert joined WHERE joined.alert_id = matched.alert_id)
             ORDER BY alert.detected_at, alert.alert_id""";
    private static final String UNCLOSED_CASE = """
            SELECT DISTINCT examined.case_id
              FROM aml_alert_sanctions_match matched
              JOIN aml_case_alert joined USING (alert_id)
              JOIN aml_case examined USING (case_id)
             WHERE matched.grouping_key = :match AND examined.status <> 'CLOSED'""";
    private static final String EXAMINED = """
            SELECT DISTINCT alert.account_id, list.source, matched.list_entry_id
              FROM aml_case_alert joined
              JOIN aml_alert alert USING (alert_id)
              JOIN aml_alert_sanctions_match matched USING (alert_id)
              JOIN sanctions_list_version list ON list.version_id = matched.list_version_id
             WHERE joined.case_id = :caseId
             ORDER BY alert.account_id, list.source, matched.list_entry_id""";

    private final JdbcClient jdbc;

    JdbcSanctionsRepeats(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lock(MatchGroupingKey match) {
        jdbc.sql(LOCK).param("match", match.toString()).query((row, number) -> number).single();
    }

    @Override
    public List<AlertId> outsideCases(MatchGroupingKey match) {
        return jdbc.sql(OUTSIDE_CASES).param("match", match.toString())
                .query((row, number) -> new AlertId(row.getObject("alert_id", UUID.class))).list();
    }

    @Override
    public Optional<CaseId> unclosedCaseOf(MatchGroupingKey match) {
        return jdbc.sql(UNCLOSED_CASE).param("match", match.toString())
                .query((row, number) -> new CaseId(row.getObject("case_id", UUID.class))).optional();
    }

    @Override
    public List<MatchGroupingKey> examinedBy(CaseId id) {
        return jdbc.sql(EXAMINED).param("caseId", id.value())
                .query((row, number) -> new MatchGroupingKey(new AccountId(row.getObject("account_id", UUID.class)),
                        SanctionsSource.valueOf(row.getString("source")),
                        new ListEntryId(row.getString("list_entry_id")))).list();
    }
}
