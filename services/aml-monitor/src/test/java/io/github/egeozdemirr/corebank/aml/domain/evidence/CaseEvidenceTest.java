package io.github.egeozdemirr.corebank.aml.domain.evidence;

import static io.github.egeozdemirr.corebank.aml.support.TestCasework.account;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.egeozdemirr.corebank.aml.domain.casework.AmlCase;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseStep;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureOutcome;
import io.github.egeozdemirr.corebank.aml.domain.casework.ClosureReason;
import io.github.egeozdemirr.corebank.aml.domain.casework.TriagedAlert;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.support.TestEvidence;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Evidence is whole or it is none (ADR-0034). */
class CaseEvidenceTest {

    private final CaseEvidence evidence = TestEvidence.of(ClosureOutcome.FALSE_POSITIVE,
            ClosureReason.NOT_THE_LISTED_PARTY);

    @Test
    void evidence_isOfAClosedCase_withEveryStepAndRuleVersion() {
        List<CaseStep> withoutTheFirst = evidence.steps().subList(1, evidence.steps().size());

        assertRefused(TestEvidence.pendingCase(), evidence.steps(), evidence.alerts(), evidence.rules(), "closed");
        assertRefused(evidence.closedCase(), withoutTheFirst, evidence.alerts(), evidence.rules(), "every step");
        assertRefused(evidence.closedCase(), evidence.steps(), evidence.alerts(), List.of(), "rule version");
        assertRefused(evidence.closedCase(), evidence.steps(), List.of(), evidence.rules(), "alerts");
    }

    /** A code alone does not say why a case was closed. */
    @Test
    void evidence_hasTheNoteTheClosureWasProposedWith() {
        ConfidentialEvidence withoutNotes = new ConfidentialEvidence(List.of(), evidence.confidential().parties());

        assertThatIllegalArgumentException().isThrownBy(() -> new CaseEvidence(evidence.closedCase(),
                evidence.steps(), evidence.alerts(), evidence.rules(), withoutNotes)).withMessageContaining("why");
    }

    @Test
    void aDigest_isWhatSha256sumPrints() {
        assertThat(Sha256Digest.of("abc".getBytes(StandardCharsets.UTF_8)))
                .hasToString("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThatIllegalArgumentException().isThrownBy(() -> new Sha256Digest("BA78"));
    }

    @Test
    void aPack_isNotEmpty_andItsBytesAreItsOwn() {
        byte[] content = {1, 2};
        Sha256Digest digest = Sha256Digest.of(content);
        EvidencePack pack = new EvidencePack(evidence.closedCase().id(), 1, account(), evidence.approval(), digest,
                content);
        content[0] = 9;

        assertThat(pack.content()).containsExactly(1, 2);
        assertThatIllegalArgumentException().isThrownBy(() -> new EvidencePack(evidence.closedCase().id(), 1,
                account(), evidence.approval(), digest, new byte[0]));
    }

    private void assertRefused(AmlCase amlCase, List<CaseStep> steps, List<TriagedAlert> alerts,
                               List<RegisteredRuleVersion> rules, String why) {
        assertThatIllegalArgumentException().isThrownBy(() -> new CaseEvidence(amlCase, steps, alerts, rules,
                evidence.confidential())).withMessageContaining(why);
    }
}
