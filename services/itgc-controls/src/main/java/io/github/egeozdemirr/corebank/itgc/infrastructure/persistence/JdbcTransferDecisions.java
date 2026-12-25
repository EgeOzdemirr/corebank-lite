package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.application.TransferDecisions;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision;
import io.github.egeozdemirr.corebank.itgc.domain.transfer.TransferDecision.Approval;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The tested_transfer_decision table; the database refuses to change or remove a row (V10, V12). */
@Repository
class JdbcTransferDecisions implements TransferDecisions {

    private final JdbcClient jdbc;

    JdbcTransferDecisions(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(TransferDecision decision) {
        jdbc.sql("""
                        INSERT INTO tested_transfer_decision
                            (event_id, kind, decision_id, happened_at, requested_by, checked_by,
                             approval_required, approval_policy_version)
                        VALUES (:eventId, :kind, :id, :happenedAt, :requestedBy, :checkedBy,
                                :approvalRequired, :approvalPolicyVersion)
                        ON CONFLICT (event_id) DO NOTHING""")
                .param("eventId", decision.eventId())
                .param("kind", decision.kind().name())
                .param("id", decision.id())
                .param("happenedAt", Timestamp.from(decision.happenedAt()))
                .param("requestedBy", decision.requestedBy())
                .param("checkedBy", decision.checkedBy().orElse(null))
                .param("approvalRequired", decision.approval().required().orElse(null))
                .param("approvalPolicyVersion", decision.approval().policyVersion().orElse(null))
                .update();
    }

    @Override
    public List<TransferDecision> all() {
        return jdbc.sql("""
                        SELECT event_id, kind, decision_id, happened_at, requested_by, checked_by,
                               approval_required, approval_policy_version
                          FROM tested_transfer_decision""")
                .query((row, rowNumber) -> decision(row)).list();
    }

    private static TransferDecision decision(ResultSet row) throws SQLException {
        return new TransferDecision(row.getObject("event_id", UUID.class),
                TransferDecision.Kind.valueOf(row.getString("kind")), row.getObject("decision_id", UUID.class),
                row.getTimestamp("happened_at").toInstant(), row.getString("requested_by"),
                Optional.ofNullable(row.getString("checked_by")),
                new Approval(Optional.ofNullable(row.getObject("approval_required", Boolean.class)),
                        Optional.ofNullable(row.getObject("approval_policy_version", Integer.class))));
    }
}
