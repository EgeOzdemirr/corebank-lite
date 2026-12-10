package io.github.egeozdemirr.corebank.openbanking.support;

import io.github.egeozdemirr.corebank.openbanking.application.InformationRead;
import io.github.egeozdemirr.corebank.openbanking.application.port.AccountInformationReads;
import java.util.ArrayList;
import java.util.List;

/** Keeps every recorded account information read with its outcome, in order. */
public final class RecordingInformationReads implements AccountInformationReads {

    private final List<Recorded> recorded = new ArrayList<>();

    @Override
    public void record(InformationRead read, String outcome) {
        recorded.add(new Recorded(read, outcome));
    }

    public List<Recorded> recorded() {
        return List.copyOf(recorded);
    }

    /** The Spring test context keeps this fake between tests. */
    public void clear() {
        recorded.clear();
    }

    public record Recorded(InformationRead read, String outcome) {
    }
}
