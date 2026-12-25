package io.github.egeozdemirr.corebank.itgc.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Runs scripts/verify-evidence-pack.sh as whoever holds a pack would (ADR-0034). */
public final class VerificationScript {

    public static final String OPEN = "--open";
    public static final String KEY = "EVIDENCE_PACK_KEY";
    public static final int VERIFIED = 0;
    public static final int MISMATCH = 1;
    public static final int VERIFIED_BUT_NOT_OPENED = 3;

    private static final Path SCRIPT = Path.of("..", "..", "scripts", "verify-evidence-pack.sh");

    private final Path directory;

    public VerificationScript(Path directory) {
        this.directory = directory;
    }

    public Path save(byte[] pack) {
        try {
            return Files.write(directory.resolve("pack.zip"), pack);
        } catch (IOException unwritable) {
            throw new UncheckedIOException(unwritable);
        }
    }

    public Result run(Map<String, String> environment, String... arguments) {
        Path output = directory.resolve("output.txt");
        ProcessBuilder script = new ProcessBuilder(Stream.concat(Stream.of("bash", SCRIPT.toString()),
                Stream.of(arguments)).toList()).redirectErrorStream(true).redirectOutput(output.toFile());
        script.environment().keySet().removeAll(List.of(KEY, "GATEWAY_URL", "KEYCLOAK_URL"));
        script.environment().putAll(environment);
        try {
            int exitCode = script.start().waitFor();
            return new Result(exitCode, Files.readString(output, StandardCharsets.UTF_8));
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
    }

    /** How the script ended and everything it printed. */
    public record Result(int exitCode, String output) {
    }
}
