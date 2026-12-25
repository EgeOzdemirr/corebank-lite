package io.github.egeozdemirr.corebank.itgc.domain.pack;

import java.util.Objects;

/** The evidence of an audit period as one ZIP file, fixed when it was made (ADR-0034). */
public final class EvidencePack {

    private final PackSummary summary;
    private final byte[] content;

    public EvidencePack(PackSummary summary, byte[] content) {
        this.summary = Objects.requireNonNull(summary, "summary");
        this.content = content.clone();
        if (content.length == 0) {
            throw new IllegalArgumentException("an evidence pack is not empty");
        }
    }

    public PackSummary summary() {
        return summary;
    }

    public byte[] content() {
        return content.clone();
    }
}
