package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.transfer.application.SystemActor;
import io.github.egeozdemirr.corebank.transfer.application.port.ActorContext;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Records as whom and under which correlation id each piece of work ran. */
public final class RecordingActorContext implements ActorContext {

    private final List<Run> runs = new ArrayList<>();

    @Override
    public <T> T runAs(SystemActor actor, String correlationId, Supplier<T> work) {
        runs.add(new Run(actor, correlationId));
        return work.get();
    }

    public List<Run> runs() {
        return List.copyOf(runs);
    }

    public record Run(SystemActor actor, String correlationId) {
    }
}
