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
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;

/**
 * OFAC's SDN.XML: {@code sdnList} with {@code publshInformation} (sic, as OFAC spells it) and one {@code sdnEntry} per
 * entry. Vessels and aircraft are left out, because a transfer's party is a person or an organisation; strong aliases
 * are kept and weak ones left out, which OFAC does not expect to be screened. The publication date has no time or
 * zone and is taken as midnight UTC. Its {@code Record_Count} must equal the entries in the file.
 */
@Component
class OfacSdnSource implements SanctionsListSource {

    private static final SanctionsSource SOURCE = SanctionsSource.OFAC_SDN;
    private static final DateTimeFormatter PUBLISH_DATE = DateTimeFormatter.ofPattern("MM/dd/yyyy");
    private static final String INDIVIDUAL = "Individual";
    private static final String ENTITY = "Entity";
    private static final String STRONG = "strong";
    private static final String LAST_NAME = "lastName";

    @Override
    public SanctionsSource source() {
        return SOURCE;
    }

    @Override
    public SanctionsList read(InputStream xml) {
        Element root = ListDocuments.root(xml, SOURCE, "sdnList");
        Element publication = ListDocuments.child(root, "publshInformation").orElseThrow(
                () -> new InvalidSanctionsListException(SOURCE + ": sdnList has no publshInformation"));
        List<Element> entries = ListDocuments.children(root, "sdnEntry");
        requireRecordCount(publication, entries.size());
        List<SanctionsListEntry> parties = new ArrayList<>();
        for (Element entry : entries) {
            partyType(entry).ifPresent(type -> parties.add(new SanctionsListEntry(
                    new ListEntryId(ListDocuments.requiredChildText(entry, "uid", SOURCE)), type, names(entry))));
        }
        return new SanctionsList(SOURCE, publishedAt(publication), parties);
    }

    private static void requireRecordCount(Element publication, int entries) {
        String count = ListDocuments.requiredChildText(publication, "Record_Count", SOURCE);
        if (!count.equals(Integer.toString(entries))) {
            throw new InvalidSanctionsListException(SOURCE + ": Record_Count is " + count + " but the file has "
                    + entries + " entries");
        }
    }

    private static Instant publishedAt(Element publication) {
        String date = ListDocuments.requiredChildText(publication, "Publish_Date", SOURCE);
        try {
            return LocalDate.parse(date, PUBLISH_DATE).atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException invalid) {
            throw new InvalidSanctionsListException(SOURCE + ": Publish_Date is not MM/dd/yyyy", invalid);
        }
    }

    private static Optional<PartyType> partyType(Element entry) {
        String type = ListDocuments.requiredChildText(entry, "sdnType", SOURCE);
        return switch (type) {
            case INDIVIDUAL -> Optional.of(PartyType.INDIVIDUAL);
            case ENTITY -> Optional.of(PartyType.ENTITY);
            default -> Optional.empty();
        };
    }

    private static List<ListedName> names(Element entry) {
        List<ListedName> names = new ArrayList<>();
        names.add(name(entry));
        ListDocuments.child(entry, "akaList").ifPresent(akas -> ListDocuments.children(akas, "aka").stream()
                .filter(aka -> STRONG.equals(ListDocuments.childText(aka, "category").orElse(STRONG)))
                .map(OfacSdnSource::name)
                .forEach(names::add));
        return names;
    }

    /** OFAC splits an individual's name into given names and a last name; an entity has a last name only. */
    private static ListedName name(Element named) {
        String lastName = ListDocuments.requiredChildText(named, LAST_NAME, SOURCE);
        return new ListedName(Stream.concat(ListDocuments.childText(named, "firstName").stream(), Stream.of(lastName))
                .collect(Collectors.joining(" ")));
    }
}
