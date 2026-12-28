package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.function.Function;
import org.apache.kafka.common.KafkaFuture;

/** Waits for the client's answers; a failure says which call failed and why. */
final class Calls {

    private Calls() {
    }

    static <T> T answerOf(String description, KafkaFuture<T> call) {
        try {
            return call.toCompletionStage().toCompletableFuture().join();
        } catch (CompletionException exception) {
            throw new SetupException(description + " failed: " + exception.getCause(), exception);
        }
    }

    /** Waits for all of them before it fails, so that one run names everything that is wrong. */
    static <K> void waitForAll(Function<K, String> description, Map<K, KafkaFuture<Void>> calls) {
        List<String> failures = new ArrayList<>();
        calls.forEach((key, call) -> {
            try {
                answerOf(description.apply(key), call);
            } catch (SetupException exception) {
                failures.add(exception.getMessage());
            }
        });
        if (!failures.isEmpty()) {
            throw new SetupException(String.join(System.lineSeparator(), failures));
        }
    }
}
