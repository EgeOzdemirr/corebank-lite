package io.github.egeozdemirr.corebank.itgc.infrastructure.persistence;

import io.github.egeozdemirr.corebank.itgc.domain.control.EvidenceLine;
import io.github.egeozdemirr.corebank.itgc.domain.control.ExaminedItem;
import io.github.egeozdemirr.corebank.itgc.domain.control.Subject;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** What a run keeps about single items with their facts: the auditor's sample and the lines of the report. */
@Component
class JdbcExaminedItems {

    private static final TypeReference<Map<String, String>> FACTS = new TypeReference<>() {
    };
    private static final String RUN_ID = "runId";

    private final JdbcClient jdbc;
    private final JsonMapper jsonMapper;

    JdbcExaminedItems(JdbcClient jdbc, JsonMapper jsonMapper) {
        this.jdbc = jdbc;
        this.jsonMapper = jsonMapper;
    }

    void addSample(UUID runId, List<ExaminedItem> items) {
        for (int line = 0; line < items.size(); line++) {
            insert("""
                    INSERT INTO itgc_sample (run_id, line_number, subject_id, subject_name, facts)
                    VALUES (:runId, :line, :subjectId, :subjectName, CAST(:facts AS jsonb))""",
                    runId, line, items.get(line)).update();
        }
    }

    void addEvidence(UUID runId, List<EvidenceLine> evidence) {
        for (int line = 0; line < evidence.size(); line++) {
            insert("""
                    INSERT INTO itgc_evidence (run_id, line_number, kind, subject_id, subject_name, facts)
                    VALUES (:runId, :line, :kind, :subjectId, :subjectName, CAST(:facts AS jsonb))""",
                    runId, line, evidence.get(line).item()).param("kind", evidence.get(line).kind()).update();
        }
    }

    private JdbcClient.StatementSpec insert(String statement, UUID runId, int line, ExaminedItem item) {
        return jdbc.sql(statement)
                .param(RUN_ID, runId)
                .param("line", line + 1)
                .param("subjectId", item.subject().id())
                .param("subjectName", item.subject().name())
                .param("facts", jsonMapper.writeValueAsString(item.facts()));
    }

    List<ExaminedItem> sampleOf(UUID runId) {
        return jdbc.sql("SELECT * FROM itgc_sample WHERE run_id = :runId ORDER BY line_number")
                .param(RUN_ID, runId)
                .query((row, rowNumber) -> item(row))
                .list();
    }

    List<EvidenceLine> evidenceOf(UUID runId) {
        return jdbc.sql("SELECT * FROM itgc_evidence WHERE run_id = :runId ORDER BY line_number")
                .param(RUN_ID, runId)
                .query((row, rowNumber) -> new EvidenceLine(row.getString("kind"), item(row)))
                .list();
    }

    private ExaminedItem item(ResultSet row) throws SQLException {
        return new ExaminedItem(new Subject(row.getString("subject_id"), row.getString("subject_name")),
                jsonMapper.readValue(row.getString("facts"), FACTS));
    }
}
