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
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * The UN Security Council's consolidated.xml: {@code CONSOLIDATED_LIST} with {@code INDIVIDUALS} and {@code ENTITIES}.
 * An entry is named by its reference number (such as {@code QDi.001}); an individual's name is its first to fourth
 * names in order, an entity's its first name. Aliases of low quality are left out. {@code dateGenerated} has no zone
 * and is taken as UTC.
 */
@Component
class UnConsolidatedSource implements SanctionsListSource {

    private static final SanctionsSource SOURCE = SanctionsSource.UN_CONSOLIDATED;
    private static final List<String> NAME_PARTS = List.of("FIRST_NAME", "SECOND_NAME", "THIRD_NAME", "FOURTH_NAME");
    private static final String LOW_QUALITY = "Low";

    @Override
    public SanctionsSource source() {
        return SOURCE;
    }

    @Override
    public SanctionsList read(InputStream xml) {
        Element root = ListDocuments.root(xml, SOURCE, "CONSOLIDATED_LIST");
        List<SanctionsListEntry> entries = new ArrayList<>();
        entries.addAll(entries(root, "INDIVIDUALS", "INDIVIDUAL", PartyType.INDIVIDUAL, "INDIVIDUAL_ALIAS"));
        entries.addAll(entries(root, "ENTITIES", "ENTITY", PartyType.ENTITY, "ENTITY_ALIAS"));
        return new SanctionsList(SOURCE, generatedAt(root), entries);
    }

    private static List<SanctionsListEntry> entries(Element root, String group, String element, PartyType type,
                                                    String alias) {
        return ListDocuments.child(root, group).stream()
                .flatMap(entries -> ListDocuments.children(entries, element).stream())
                .map(entry -> new SanctionsListEntry(
                        new ListEntryId(ListDocuments.requiredChildText(entry, "REFERENCE_NUMBER", SOURCE)), type,
                        names(entry, alias)))
                .toList();
    }

    private static List<ListedName> names(Element entry, String alias) {
        List<ListedName> names = new ArrayList<>();
        fullName(entry).ifPresent(names::add);
        ListDocuments.children(entry, alias).stream()
                .filter(aliasElement -> !LOW_QUALITY.equals(ListDocuments.childText(aliasElement, "QUALITY")
                        .orElse("")))
                .flatMap(aliasElement -> ListDocuments.childText(aliasElement, "ALIAS_NAME").stream())
                .map(ListedName::new)
                .forEach(names::add);
        return names;
    }

    private static Optional<ListedName> fullName(Element entry) {
        String name = NAME_PARTS.stream().flatMap(part -> ListDocuments.childText(entry, part).stream())
                .collect(Collectors.joining(" "));
        return Stream.of(name).filter(text -> !text.isEmpty()).map(ListedName::new).findFirst();
    }

    private static Instant generatedAt(Element root) {
        String generated = ListDocuments.requiredAttribute(root, "dateGenerated", SOURCE);
        try {
            return LocalDateTime.parse(generated).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException invalid) {
            throw new InvalidSanctionsListException(SOURCE + ": dateGenerated is not an ISO date and time", invalid);
        }
    }
}
