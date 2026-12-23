package io.github.egeozdemirr.corebank.aml.infrastructure.persistence;

import io.github.egeozdemirr.corebank.aml.application.EvidencePacks;
import io.github.egeozdemirr.corebank.aml.domain.alert.AccountId;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The aml_evidence_pack table (V12): one row per closed case, which the database refuses to change or remove. */
@Repository
class JdbcEvidencePacks implements EvidencePacks {

    private static final String ADD = """
            INSERT INTO aml_evidence_pack (case_id, case_version, manifest_sha256, content)
            VALUES (:caseId, :caseVersion, :manifestDigest, :content)""";
    private static final String FIND = """
            SELECT pack.case_id, pack.case_version, pack.manifest_sha256, pack.content, closed.account_id,
                   closed.closed_by, closed.closed_at
              FROM aml_evidence_pack pack JOIN aml_case closed USING (case_id)
             WHERE pack.case_id = :caseId""";
    private static final String CASE_ID = "caseId";

    private final JdbcClient jdbc;

    JdbcEvidencePacks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void add(EvidencePack pack) {
        jdbc.sql(ADD)
                .param(CASE_ID, pack.caseId().value())
                .param("caseVersion", pack.caseVersion())
                .param("manifestDigest", pack.manifestDigest().hex())
                .param("content", pack.content(), Types.BINARY)
                .update();
    }

    @Override
    public Optional<EvidencePack> find(CaseId id) {
        return jdbc.sql(FIND).param(CASE_ID, id.value()).query((row, number) -> read(row)).optional();
    }

    private static EvidencePack read(ResultSet row) throws SQLException {
        return new EvidencePack(new CaseId(row.getObject("case_id", UUID.class)), row.getInt("case_version"),
                new AccountId(row.getObject("account_id", UUID.class)),
                Rows.staffAction(row, "closed_by", "closed_at").orElseThrow(),
                new Sha256Digest(row.getString("manifest_sha256")), row.getBytes("content"));
    }
}
