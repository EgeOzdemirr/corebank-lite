package io.github.egeozdemirr.corebank.audit.infrastructure.subject;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.audit.domain.subject.SubjectType;
import io.github.egeozdemirr.corebank.contracts.EventCatalog;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Nobody would notice a subject field without a rule: the search would only find less. So every id field of every event
 * is either a subject here or listed as none (ADR-0039).
 */
class SubjectRulesTest {

    private static final Pattern ID_FIELD = Pattern.compile("[a-z]\\w*Ids?");
    /** Fields that name a person of the staff, a third party, or a thing the audit trail is not searched by. */
    private static final Set<String> NO_SUBJECTS = Set.of("makerUserId", "checkerUserId", "initiatingClientId",
            "reversalId", "reversalIds", "reversalRequesterUserId", "reversalCheckerUserId", "postingId", "consentId",
            "tppClientId", "paymentId", "ruleId", "triggeringEventIds", "listEntryId", "listVersionId", "reviewId",
            "runId", "controlId", "packId", "AccessReviewChanged.accountId");

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @ParameterizedTest
    @EnumSource(EventCatalog.class)
    void everyIdField_isASubjectOrListedAsNone(EventCatalog event) {
        Map<String, SubjectType> rule = SubjectRules.fieldsOf(event.eventType()).orElseThrow(() -> new AssertionError(
                "No rule for " + event.eventType() + "; add an entry, an empty one if it is about no subject"));
        Set<String> payloadFields = payloadFieldsOf(event);

        assertThat(payloadFields).as("fields the rule names").containsAll(rule.keySet());
        assertThat(payloadFields.stream().filter(field -> ID_FIELD.matcher(field).matches())
                .filter(field -> !rule.containsKey(field))
                .filter(field -> !NO_SUBJECTS.contains(field))
                .filter(field -> !NO_SUBJECTS.contains(event.eventType() + "." + field)))
                .as("id fields nobody decided on").isEmpty();
    }

    /**
     * The rules as they were when their version was given out. A changed line finds other records than the index holds,
     * so it needs a new version, which builds the index again, and a new file; a new event type only adds its line.
     */
    @Test
    void changedRules_haveANewVersion() {
        String file = "subject-rules-v" + SubjectRules.VERSION + ".txt";

        assertThat(rulesAsText()).as("raise SubjectRules.VERSION if a line of %s changes", file)
                .containsExactlyElementsOf(linesOf(file));
    }

    /** Or a search for one of them would leave no trace in the next search for it. */
    @Test
    void whoeverSearchedForASubject_isFoundByIt_whateverItsType() {
        assertThat(SubjectRules.FIELDS_BY_EVENT_TYPE.get("AuditRecordsRead").values())
                .containsExactlyInAnyOrder(SubjectType.values());
    }

    private static List<String> rulesAsText() {
        return SubjectRules.FIELDS_BY_EVENT_TYPE.entrySet().stream()
                .map(rule -> (rule.getKey() + " " + rule.getValue().entrySet().stream()
                        .map(field -> field.getKey() + "=" + field.getValue()).sorted()
                        .collect(Collectors.joining(" "))).strip())
                .sorted().toList();
    }

    /** Also those of the schemas a payload is put together from; nested objects are not looked into. */
    private Set<String> payloadFieldsOf(EventCatalog event) {
        URI schema = URI.create(EventCatalog.SCHEMA_CLASSPATH_ROOT + event.schemaPath());
        Set<String> fields = new TreeSet<>();
        addFields(schema, read(schema).path("properties").path("payload"), fields);
        return fields;
    }

    private void addFields(URI schema, JsonNode node, Set<String> fields) {
        fields.addAll(node.path("properties").propertyNames());
        node.path("allOf").values().forEach(part -> addFields(schema, part, fields));
        if (node.has("$ref")) {
            URI referenced = schema.resolve(node.path("$ref").asString());
            addFields(referenced, read(referenced), fields);
        }
    }

    private JsonNode read(URI schema) {
        return jsonMapper.readTree(textOf(schema.getPath()));
    }

    private static List<String> linesOf(String resource) {
        return Arrays.asList(textOf(resource).strip().split("\n"));
    }

    private static String textOf(String resource) {
        try (InputStream content = SubjectRulesTest.class.getClassLoader().getResourceAsStream(resource)) {
            assertThat(content).as(resource).isNotNull();
            return new String(content.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
