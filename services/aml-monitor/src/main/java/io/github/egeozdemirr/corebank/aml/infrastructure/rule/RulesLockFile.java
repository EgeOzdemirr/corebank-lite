package io.github.egeozdemirr.corebank.aml.infrastructure.rule;

import io.github.egeozdemirr.corebank.aml.domain.rule.ParameterDigest;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleId;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleReference;
import io.github.egeozdemirr.corebank.aml.domain.rule.RuleVersion;
import io.github.egeozdemirr.corebank.aml.domain.rule.RulesLock;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.core.io.Resource;

/**
 * Reads rules.lock: one line per rule version, "rule version digest", such as "R01 1 3fa9…"; blank lines and lines
 * starting with # are comments. A malformed or repeated line stops the start.
 */
public final class RulesLockFile {

    public static final String LOCATION = "classpath:rules.lock";

    private static final Pattern SEPARATOR = Pattern.compile("\\s+");
    private static final String COMMENT = "#";
    private static final int FIELDS = 3;
    private static final int RULE = 0;
    private static final int VERSION = 1;
    private static final int DIGEST = 2;

    private RulesLockFile() {
    }

    public static RulesLock read(Resource file) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            Map<RuleReference, ParameterDigest> digests = reader.lines()
                    .map(String::strip)
                    .filter(line -> !line.isEmpty() && !line.startsWith(COMMENT))
                    .map(RulesLockFile::entry)
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (first, second) -> {
                        throw new IllegalStateException("rules.lock names a rule version twice");
                    }));
            return new RulesLock(digests);
        } catch (IOException unreadable) {
            throw new UncheckedIOException("rules.lock cannot be read", unreadable);
        }
    }

    private static Map.Entry<RuleReference, ParameterDigest> entry(String line) {
        String[] fields = SEPARATOR.split(line);
        if (fields.length != FIELDS) {
            throw new IllegalStateException("a line of rules.lock is \"rule version digest\": " + line);
        }
        RuleReference reference = new RuleReference(new RuleId(fields[RULE]),
                new RuleVersion(Integer.parseInt(fields[VERSION])));
        return Map.entry(reference, new ParameterDigest(fields[DIGEST]));
    }
}
