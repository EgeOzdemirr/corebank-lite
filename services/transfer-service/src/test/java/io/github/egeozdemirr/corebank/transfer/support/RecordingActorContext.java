package io.github.egeozdemirr.corebank.transfer.support;

import io.github.egeozdemirr.corebank.transfer.application.SystemActor;
import io.github.egeozdemirr.corebank.transfer.application.port.ActorContext;
import io.github.egeozdemirr.corebank.transfer.domain.user.UserId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Records as whom (and a system's work under which correlation id) each piece of work ran. */
public final class RecordingActorContext implements ActorContext {

    private final List<Run> runs = new ArrayList<>();
    private final List<UserId> users = new ArrayList<>();

    @Override
    public <T> T runAs(SystemActor actor, String correlationId, Supplier<T> work) {
        runs.add(new Run(actor, correlationId));
        return work.get();
    }

    @Override
    public <T> T runFor(UserId user, Supplier<T> work) {
        users.add(user);
        return work.get();
    }

    /** The people that relayed work ran for, in order. */
    public List<UserId> users() {
        return List.copyOf(users);
    }

    public List<Run> runs() {
        return List.copyOf(runs);
    }

    public record Run(SystemActor actor, String correlationId) {
    }
}
