package io.github.egeozdemirr.corebank.aml.support;

import io.github.egeozdemirr.corebank.aml.application.EvidenceEvents;
import io.github.egeozdemirr.corebank.aml.application.EvidenceFailures;
import io.github.egeozdemirr.corebank.aml.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.aml.application.EvidencePackFormat;
import io.github.egeozdemirr.corebank.aml.application.EvidencePacks;
import io.github.egeozdemirr.corebank.aml.application.RuleVersionStore;
import io.github.egeozdemirr.corebank.aml.domain.casework.CaseId;
import io.github.egeozdemirr.corebank.aml.domain.casework.PartyRetention;
import io.github.egeozdemirr.corebank.aml.domain.casework.RecordRetention;
import io.github.egeozdemirr.corebank.aml.domain.evidence.CaseEvidence;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidenceKey;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePack;
import io.github.egeozdemirr.corebank.aml.domain.evidence.EvidencePart;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyDestruction;
import io.github.egeozdemirr.corebank.aml.domain.evidence.KeyReveal;
import io.github.egeozdemirr.corebank.aml.domain.evidence.PackKeys;
import io.github.egeozdemirr.corebank.aml.domain.evidence.Sha256Digest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RegisteredRuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.evidence.Sha256;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Every port of evidence packs in memory; a pack's content is the evidence's text, enough to see what went in. */
public final class InMemoryEvidence implements EvidencePackFormat, EvidencePacks, EvidenceKeys, EvidenceEvents,
        EvidenceFailures, RuleVersionStore {

    private final Map<CaseId, EvidencePack> packs = new LinkedHashMap<>();
    private final List<EvidencePack> announced = new ArrayList<>();
    private final Map<RuleReference, RegisteredRuleVersion> rules = new LinkedHashMap<>();
    private final Map<CaseId, PackKeys> keys = new LinkedHashMap<>();
    private final Set<EvidencePart> lost = EnumSet.noneOf(EvidencePart.class);
    private final List<KeyDestruction> due = new ArrayList<>();
    private final List<KeyReveal> keyReveals = new ArrayList<>();
    private final List<KeyDestruction> keyDestructions = new ArrayList<>();
    private final List<CaseId> failures = new ArrayList<>();
    private boolean failing;

    /** With the rule versions that {@link TestCasework}'s alerts name. */
    public static InMemoryEvidence withKnownRules() {
        InMemoryEvidence evidence = new InMemoryEvidence();
        TestCasework.registeredRules().forEach(evidence::addIfAbsent);
        return evidence;
    }

    public List<EvidencePack> announced() {
        return List.copyOf(announced);
    }

    public List<KeyReveal> keyReveals() {
        return List.copyOf(keyReveals);
    }

    public List<KeyDestruction> keyDestructions() {
        return List.copyOf(keyDestructions);
    }

    /** The cases whose evidence was reported as not kept. */
    public List<CaseId> failures() {
        return List.copyOf(failures);
    }

    public void failToPack() {
        failing = true;
    }

    /** The keys of this part of every pack. */
    public void loseKeys(EvidencePart part) {
        lost.add(part);
    }

    /** What the database works out from closures and periods: CaseRetentionIT. */
    public void makeDue(KeyDestruction destruction) {
        due.add(destruction);
    }

    @Override
    public EvidencePack pack(CaseEvidence evidence, PackKeys packKeys) {
        if (failing) {
            throw new IllegalStateException("no pack");
        }
        byte[] content = evidence.toString().getBytes(StandardCharsets.UTF_8);
        return new EvidencePack(evidence.closedCase().id(), evidence.closedCase().version(),
                evidence.closedCase().account(), evidence.approval(), new Sha256Digest(Sha256.hexOf(content)), content);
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
    public PackKeys generate() {
        return TestPackKeys.random();
    }

    @Override
    public void add(CaseId id, PackKeys packKeys) {
        keys.put(id, packKeys);
    }

    @Override
    public Optional<EvidenceKey> keyOf(CaseId id, EvidencePart part) {
        return Optional.ofNullable(keys.get(id)).filter(kept -> !lost.contains(part)).map(kept -> kept.of(part));
    }

    @Override
    public List<KeyDestruction> destroyDueOfParties(PartyRetention retention, Instant now, int limit) {
        return destroyDue(EvidencePart.PARTIES);
    }

    @Override
    public List<KeyDestruction> destroyDueOfNotes(RecordRetention retention, Instant now, int limit) {
        return destroyDue(EvidencePart.NOTES);
    }

    private List<KeyDestruction> destroyDue(EvidencePart part) {
        List<KeyDestruction> destroyed = due.stream().filter(destruction -> destruction.part() == part).toList();
        due.removeAll(destroyed);
        return destroyed;
    }

    @Override
    public void keyRevealed(KeyReveal reveal) {
        keyReveals.add(reveal);
    }

    @Override
    public void keyDestroyed(KeyDestruction destruction) {
        keyDestructions.add(destruction);
    }

    @Override
    public void notKept(CaseId id) {
        failures.add(id);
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
