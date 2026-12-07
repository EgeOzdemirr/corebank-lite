package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.transfer.application.ReversalPostingOutcome;
import io.github.egeozdemirr.corebank.transfer.application.port.LedgerReversalGateway;
import io.github.egeozdemirr.corebank.transfer.domain.reversal.ReversalId;
import io.github.egeozdemirr.corebank.transfer.domain.transfer.TransferId;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Answers reversal postings from a script; once the script is empty every reversal is posted at {@link #POSTED_AT}. */
public final class ScriptedReversalGateway implements LedgerReversalGateway {

    public static final Instant POSTED_AT = Instant.parse("2026-10-08T10:00:05Z");

    private final Deque<ReversalPostingOutcome> script = new ArrayDeque<>();
    private final List<ReversalId> calls = new ArrayList<>();

    public void willAnswer(ReversalPostingOutcome outcome) {
        script.add(outcome);
    }

    /** The reversal ids posted so far, in order; a retry repeats the same id. */
    public List<ReversalId> calls() {
        return List.copyOf(calls);
    }

    @Override
    public ReversalPostingOutcome reverse(ReversalId reversalId, TransferId transferId) {
        calls.add(reversalId);
        return script.isEmpty() ? new ReversalPostingOutcome.Posted(POSTED_AT) : script.poll();
    }
}
