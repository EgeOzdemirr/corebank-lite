package io.github.egeozdemirr.corebank.itgc.support;

import io.github.egeozdemirr.corebank.itgc.application.EvidenceKeys;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePackEvents;
import io.github.egeozdemirr.corebank.itgc.application.EvidencePacks;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidenceKey;
import io.github.egeozdemirr.corebank.itgc.domain.pack.EvidencePack;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyDestruction;
import io.github.egeozdemirr.corebank.itgc.domain.pack.KeyReveal;
import io.github.egeozdemirr.corebank.itgc.domain.pack.PackSummary;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Packs and their keys in memory, and everything announced about them. */
public final class InMemoryEvidencePacks implements EvidencePacks, EvidenceKeys, EvidencePackEvents {

    private final Map<UUID, EvidencePack> packs = new LinkedHashMap<>();
    private final Map<UUID, EvidenceKey> keys = new LinkedHashMap<>();
    private final List<Object> announced = new ArrayList<>();

    @Override
    public void add(EvidencePack pack) {
        packs.put(pack.summary().id(), pack);
    }

    @Override
    public Optional<EvidencePack> find(UUID id) {
        return Optional.ofNullable(packs.get(id));
    }

    @Override
    public List<PackSummary> latest(int limit) {
        return packs.values().stream().map(EvidencePack::summary).limit(limit).toList();
    }

    @Override
    public EvidenceKey generate() {
        return TestPeriods.KEY;
    }

    @Override
    public void add(UUID packId, EvidenceKey key) {
        keys.put(packId, key);
    }

    @Override
    public Optional<EvidenceKey> keyOf(UUID packId) {
        return Optional.ofNullable(keys.get(packId));
    }

    @Override
    public List<KeyDestruction> destroyOfPacksMadeUntil(Instant madeUntil, Instant now, int limit) {
        List<KeyDestruction> destroyed = packs.values().stream().map(EvidencePack::summary)
                .filter(pack -> keys.containsKey(pack.id()) && !pack.createdAt().isAfter(madeUntil)).limit(limit)
                .map(pack -> new KeyDestruction(pack.id(), pack.createdAt(), now)).toList();
        destroyed.forEach(key -> keys.remove(key.packId()));
        return destroyed;
    }

    @Override
    public void generated(PackSummary pack) {
        announced.add(pack);
    }

    @Override
    public void keyRevealed(KeyReveal reveal) {
        announced.add(reveal);
    }

    @Override
    public void keyDestroyed(KeyDestruction destruction) {
        announced.add(destruction);
    }

    public List<Object> announced() {
        return List.copyOf(announced);
    }
}
