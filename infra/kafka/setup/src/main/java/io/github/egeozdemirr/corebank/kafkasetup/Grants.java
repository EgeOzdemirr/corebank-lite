package io.github.egeozdemirr.corebank.kafkasetup;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import org.apache.kafka.common.acl.AccessControlEntry;
import org.apache.kafka.common.acl.AclBinding;
import org.apache.kafka.common.acl.AclOperation;
import org.apache.kafka.common.acl.AclPermissionType;
import org.apache.kafka.common.resource.PatternType;
import org.apache.kafka.common.resource.Resource;
import org.apache.kafka.common.resource.ResourcePattern;
import org.apache.kafka.common.resource.ResourceType;

/**
 * One line of acls.sh: the users, separated by commas, and what they may do, in the words of kafka-acls.sh. As there,
 * every user gets every operation on every resource of the line.
 */
final class Grants {

    private static final String EVERY_HOST = "*";
    private static final String CLUSTER_OPTION = "--cluster";
    private static final String BLANKS = "\\s+";

    private final String line;
    private final List<AclOperation> operations = new ArrayList<>();
    private final List<Resource> resources = new ArrayList<>();
    private PatternType patternType = PatternType.LITERAL;

    private Grants(String line) {
        this.line = line;
    }

    static List<AclBinding> parse(String line) {
        List<String> words = Arrays.asList(line.strip().split(BLANKS));
        Grants grants = new Grants(line);
        grants.readOptions(words.subList(1, words.size()));
        if (grants.operations.isEmpty() || grants.resources.isEmpty()) {
            throw grants.notUnderstood("it needs an operation and a resource");
        }
        return Arrays.stream(words.getFirst().split(",")).flatMap(user -> grants.resources.stream()
                .flatMap(resource -> grants.operations.stream()
                        .map(operation -> grants.binding(user, resource, operation)))).toList();
    }

    private void readOptions(List<String> words) {
        int next = 0;
        while (next < words.size()) {
            String option = words.get(next);
            next++;
            if (CLUSTER_OPTION.equals(option)) {
                resources.add(Resource.CLUSTER);
                continue;
            }
            if (next == words.size()) {
                throw notUnderstood(option + " has no value");
            }
            readOption(option, words.get(next));
            next++;
        }
    }

    private void readOption(String option, String value) {
        switch (option) {
            case "--operation" -> operations.add(operation(value));
            case "--topic" -> resources.add(new Resource(ResourceType.TOPIC, value));
            case "--group" -> resources.add(new Resource(ResourceType.GROUP, value));
            case "--transactional-id" -> resources.add(new Resource(ResourceType.TRANSACTIONAL_ID, value));
            case "--resource-pattern-type" -> {
                patternType = patternType(value);
            }
            default -> throw notUnderstood("unknown option " + option);
        }
    }

    /** IdempotentWrite is IDEMPOTENT_WRITE in the client. */
    private AclOperation operation(String name) {
        AclOperation operation = AclOperation.fromString(name.replaceAll("([a-z])([A-Z])", "$1_$2"));
        if (operation.isUnknown()) {
            throw notUnderstood("unknown operation " + name);
        }
        return operation;
    }

    private PatternType patternType(String name) {
        PatternType type = PatternType.fromString(name.toUpperCase(Locale.ROOT));
        if (!type.isSpecific()) {
            throw notUnderstood("unknown pattern type " + name);
        }
        return type;
    }

    private AclBinding binding(String user, Resource resource, AclOperation operation) {
        return new AclBinding(new ResourcePattern(resource.resourceType(), resource.name(), patternType),
                new AccessControlEntry("User:" + user, EVERY_HOST, operation, AclPermissionType.ALLOW));
    }

    private SetupException notUnderstood(String why) {
        return new SetupException("acls.sh lists a grant that is not understood, " + why + ": " + line);
    }
}
