package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.InvalidSanctionsListException;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListedName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyType;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.io.InputStream;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * The EU's consolidated financial sanctions list, its full XML export: {@code export} with one {@code sanctionEntity}
 * per entry, named by its {@code logicalId}. A {@code subjectType} of {@code person} is an individual, anything else
 * an organisation. Each {@code nameAlias} gives a name, its {@code wholeName} or else its parts; aliases marked
 * {@code strong="false"} are left out. {@code generationDate} carries its offset.
 */
@Component
class EuFsfSource implements SanctionsListSource {

    private static final SanctionsSource SOURCE = SanctionsSource.EU_FSF;
    private static final String PERSON = "person";
    private static final String CODE = "code";
    private static final List<String> NAME_PARTS = List.of("firstName", "middleName", "lastName");

    @Override
    public SanctionsSource source() {
        return SOURCE;
    }

    @Override
    public SanctionsList read(InputStream xml) {
        Element root = ListDocuments.root(xml, SOURCE, "export");
        List<SanctionsListEntry> entries = ListDocuments.children(root, "sanctionEntity").stream()
                .map(EuFsfSource::entry)
                .toList();
        return new SanctionsList(SOURCE, generatedAt(root), entries);
    }

    private static SanctionsListEntry entry(Element entity) {
        return new SanctionsListEntry(new ListEntryId(ListDocuments.requiredAttribute(entity, "logicalId", SOURCE)),
                partyType(entity), ListDocuments.children(entity, "nameAlias").stream()
                        .filter(alias -> !"false".equals(alias.getAttribute("strong")))
                        .flatMap(alias -> name(alias).stream())
                        .toList());
    }

    private static PartyType partyType(Element entity) {
        String code = ListDocuments.child(entity, "subjectType").flatMap(type -> ListDocuments.attribute(type, CODE))
                .orElseThrow(() -> new InvalidSanctionsListException(SOURCE + ": sanctionEntity has no subjectType"));
        return PERSON.equals(code) ? PartyType.INDIVIDUAL : PartyType.ENTITY;
    }

    private static Optional<ListedName> name(Element alias) {
        Optional<String> wholeName = ListDocuments.attribute(alias, "wholeName");
        if (wholeName.isPresent()) {
            return wholeName.map(ListedName::new);
        }
        String parts = NAME_PARTS.stream().flatMap(part -> ListDocuments.attribute(alias, part).stream())
                .collect(Collectors.joining(" "));
        return Stream.of(parts).filter(text -> !text.isEmpty()).map(ListedName::new).findFirst();
    }

    private static Instant generatedAt(Element root) {
        String generated = ListDocuments.requiredAttribute(root, "generationDate", SOURCE);
        try {
            return OffsetDateTime.parse(generated).toInstant();
        } catch (DateTimeParseException invalid) {
            throw new InvalidSanctionsListException(SOURCE + ": generationDate is not an ISO date, time and offset",
                    invalid);
        }
    }
}
