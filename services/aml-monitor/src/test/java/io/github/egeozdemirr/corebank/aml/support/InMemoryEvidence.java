package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.EvidenceEvents;
import io.github.egeozdemirr.corebank.aml.application.EvidencePackFormat;
import io.github.egeozdemirr.corebank.aml.application.EvidencePacks;
import io.github.egeozdemirr.corebank.aml.application.RuleVersionStore;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Every port of evidence packs in memory; a pack's content is the evidence's text, enough to see what went in. */
public final class InMemoryEvidence implements EvidencePackFormat, EvidencePacks, EvidenceEvents, RuleVersionStore {

    private final Map<CaseId, EvidencePack> packs = new LinkedHashMap<>();
    private final List<EvidencePack> announced = new ArrayList<>();
    private final Map<RuleReference, RegisteredRuleVersion> rules = new LinkedHashMap<>();

    /** With the rule versions that {@link TestCasework}'s alerts name. */
    public static InMemoryEvidence withKnownRules() {
        InMemoryEvidence evidence = new InMemoryEvidence();
        TestCasework.registeredRules().forEach(evidence::addIfAbsent);
        return evidence;
    }

    public List<EvidencePack> announced() {
        return List.copyOf(announced);
    }

    @Override
    public EvidencePack pack(CaseEvidence evidence) {
        byte[] content = evidence.toString().getBytes(StandardCharsets.UTF_8);
        return new EvidencePack(evidence.closedCase().id(), evidence.closedCase().version(),
                evidence.closedCase().account(), evidence.approval(), Sha256Digest.of(content), content);
    }

    @Override
    public void add(EvidencePack pack) {
        packs.put(pack.caseId(), pack);
    }

    @Override
    public Optional<EvidencePack> find(CaseId id) {
        return Optional.ofNullable(packs.get(id));
    }

    @Override
    public void generated(EvidencePack pack) {
        announced.add(pack);
    }

    @Override
    public void addIfAbsent(RegisteredRuleVersion version) {
        rules.putIfAbsent(version.reference(), version);
    }

    @Override
    public Optional<RegisteredRuleVersion> find(RuleReference reference) {
        return Optional.ofNullable(rules.get(reference));
    }
}
