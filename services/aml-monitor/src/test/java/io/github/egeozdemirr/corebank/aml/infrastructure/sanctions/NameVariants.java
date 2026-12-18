package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.ListEntryId;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameNormaliser;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.PartyType;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsListEntry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/**
 * The labelled name variants the match threshold is chosen on (ADR-0031): from each listed entry's primary name, the
 * spellings a bank sees of that party (matches) and names of other parties that look alike (no matches). The same seed
 * gives the same set, so the curve in the ADR can be checked on every build.
 */
final class NameVariants {

    /** What a variant is, and whether it names the listed party. */
    enum Kind {
        AS_LISTED(true), ASCII(true), TRANSLITERATED(true), TYPO_SWAPPED_LETTERS(true), TYPO_DROPPED_LETTER(true),
        TYPO_DOUBLED_LETTER(true), TWO_TYPOS(true), MISSING_MIDDLE_NAME(true), REORDERED(true), WITH_TITLE(true),
        COMPANY_FORM_CHANGED(true),
        SAME_SURNAME(false), SAME_GIVEN_NAME(false), SIMILAR_SURNAME(false), GIVEN_NAME_ONLY(false),
        SIMILAR_COMPANY(false), UNRELATED(false);

        private final boolean match;

        Kind(boolean match) {
            this.match = match;
        }

        boolean match() {
            return match;
        }
    }

    /** A name to screen, what it is, and the entries it names (none for a no match). */
    record LabelledName(String name, Kind kind, Set<ListEntryId> namedEntries) {
    }

    static final long SEED = 20_261_219L;
    private static final int UNRELATED_NAMES = 30;
    private static final int MINIMUM_TYPO_LENGTH = 4;
    private static final int REPLACED_SURNAME_LETTERS = 3;
    private static final Pattern LETTERS = Pattern.compile("\\p{L}+");
    private static final Map<Character, String> ASCII_FOLD = Map.ofEntries(
            Map.entry('ş', "s"), Map.entry('Ş', "S"), Map.entry('ç', "c"), Map.entry('Ç', "C"), Map.entry('ğ', "g"),
            Map.entry('Ğ', "G"), Map.entry('ü', "u"), Map.entry('Ü', "U"), Map.entry('ö', "o"), Map.entry('Ö', "O"),
            Map.entry('ı', "i"), Map.entry('İ', "I"));
    private static final Map<Character, String> TRANSLITERATION = Map.ofEntries(
            Map.entry('ş', "sh"), Map.entry('Ş', "SH"), Map.entry('ç', "ch"), Map.entry('Ç', "CH"),
            Map.entry('ğ', "gh"), Map.entry('Ğ', "GH"));
    private static final List<String> GIVEN_NAMES = List.of("Ahmet", "Ayşe", "Burak", "Deniz", "Elif", "Emre", "Fatma",
            "Gökhan", "Hande", "İlker", "Kaan", "Leyla", "Merve", "Nihat", "Ozan", "Pınar", "Selin", "Tolga", "Umut",
            "Yasemin", "Zeynep");
    private static final List<String> SURNAMES = List.of("Kumtepeli", "Sarıçamlı", "Akdereli", "Yeşilbayırlı",
            "Karaoluklu", "Taşpınarlı", "Değirmencioğlu", "Ilgazoğlu", "Bozkırlı", "Çamlıbelli");
    private static final List<String> SURNAME_ENDINGS = List.of("lı", "oğlu", "er", "can", "soy", "türk");
    private static final List<String> COMPANY_WORDS = List.of("Yıldız", "Mavi", "Anadolu", "Ege", "Doruk", "Kuzey");
    private static final List<String> COMPANY_FORMS = List.of("A.Ş.", "LTD. ŞTİ.", "LLC", "Ltd");

    private final Random random = new Random(SEED);
    private final NameNormaliser normaliser;

    NameVariants(NameNormaliser normaliser) {
        this.normaliser = normaliser;
    }

    List<LabelledName> of(List<SanctionsList> lists) {
        List<SanctionsListEntry> entries = lists.stream().flatMap(list -> list.entries().stream()).toList();
        List<LabelledName> variants = new ArrayList<>();
        for (SanctionsListEntry entry : entries) {
            Set<ListEntryId> named = entriesNamed(entry, entries);
            String name = entry.primaryName().value();
            matches(entry, name).forEach((kind, variant) -> variants.add(new LabelledName(variant, kind, named)));
            noMatches(entry, name).forEach((kind, variant) -> variants.add(new LabelledName(variant, kind, Set.of())));
        }
        for (int index = 0; index < UNRELATED_NAMES; index++) {
            variants.add(new LabelledName(pick(GIVEN_NAMES) + " " + pick(SURNAMES), Kind.UNRELATED, Set.of()));
        }
        return variants;
    }

    /** One party listed by two publishers is two entries; a variant of its name names both. */
    private Set<ListEntryId> entriesNamed(SanctionsListEntry entry, List<SanctionsListEntry> entries) {
        String normalised = normaliser.normalise(entry.primaryName().value()).text();
        return entries.stream()
                .filter(other -> normaliser.normalise(other.primaryName().value()).text().equals(normalised))
                .map(SanctionsListEntry::entryId)
                .collect(Collectors.toUnmodifiableSet());
    }

    private Map<Kind, String> matches(SanctionsListEntry entry, String name) {
        Map<Kind, String> variants = new EnumMap<>(Kind.class);
        List<String> tokens = tokens(name);
        variants.put(Kind.AS_LISTED, name);
        replaced(name, ASCII_FOLD).ifPresent(ascii -> variants.put(Kind.ASCII, ascii));
        replaced(name, TRANSLITERATION).ifPresent(latin -> variants.put(Kind.TRANSLITERATED, latin));
        typo(tokens, this::swapped).ifPresent(typo -> variants.put(Kind.TYPO_SWAPPED_LETTERS, typo));
        typo(tokens, this::dropped).ifPresent(typo -> variants.put(Kind.TYPO_DROPPED_LETTER, typo));
        typo(tokens, this::doubled).ifPresent(typo -> variants.put(Kind.TYPO_DOUBLED_LETTER, typo));
        typo(tokens, this::swapped).flatMap(typo -> typo(tokens(typo), this::dropped))
                .ifPresent(typos -> variants.put(Kind.TWO_TYPOS, typos));
        if (tokens.size() > 1) {
            variants.put(Kind.REORDERED, String.join(" ", rotated(tokens)));
        }
        if (entry.partyType() == PartyType.INDIVIDUAL) {
            variants.put(Kind.WITH_TITLE, "Hacı " + name);
            if (tokens.size() > 2) {
                variants.put(Kind.MISSING_MIDDLE_NAME, tokens.getFirst() + " " + tokens.getLast());
            }
        } else {
            variants.put(Kind.COMPANY_FORM_CHANGED, withAnotherCompanyForm(tokens));
        }
        return variants;
    }

    private Map<Kind, String> noMatches(SanctionsListEntry entry, String name) {
        Map<Kind, String> variants = new EnumMap<>(Kind.class);
        List<String> tokens = tokens(name);
        if (entry.partyType() == PartyType.INDIVIDUAL) {
            variants.put(Kind.SAME_SURNAME, pick(GIVEN_NAMES) + " " + tokens.getLast());
            variants.put(Kind.SAME_GIVEN_NAME, tokens.getFirst() + " " + pick(SURNAMES));
            variants.put(Kind.SIMILAR_SURNAME, withSimilarSurname(tokens));
            variants.put(Kind.GIVEN_NAME_ONLY, tokens.getFirst());
        } else {
            List<String> similar = new ArrayList<>(tokens);
            similar.set(0, pick(COMPANY_WORDS));
            variants.put(Kind.SIMILAR_COMPANY, String.join(" ", similar));
        }
        return variants;
    }

    private static List<String> tokens(String name) {
        return Arrays.asList(name.split(" "));
    }

    private static Optional<String> replaced(String name, Map<Character, String> table) {
        StringBuilder replaced = new StringBuilder(name.length());
        name.chars().mapToObj(letter -> (char) letter)
                .forEach(letter -> replaced.append(table.getOrDefault(letter, String.valueOf(letter))));
        return Optional.of(replaced.toString()).filter(text -> !text.equals(name));
    }

    /** The name with one typo in one of its words long enough to be misspelt, if it has one; never in "A.Ş.". */
    private Optional<String> typo(List<String> tokens, UnaryOperator<String> misspell) {
        List<Integer> misspellable = IntStream.range(0, tokens.size())
                .filter(index -> tokens.get(index).length() >= MINIMUM_TYPO_LENGTH)
                .filter(index -> LETTERS.matcher(tokens.get(index)).matches()).boxed().toList();
        if (misspellable.isEmpty()) {
            return Optional.empty();
        }
        int at = pick(misspellable);
        List<String> misspelt = new ArrayList<>(tokens);
        misspelt.set(at, misspell.apply(tokens.get(at)));
        return Optional.of(String.join(" ", misspelt));
    }

    /** Another family: the same given names, and a surname that begins alike and ends otherwise. */
    private String withSimilarSurname(List<String> tokens) {
        String surname = tokens.getLast();
        String stem = surname.substring(0, Math.max(1, surname.length() - REPLACED_SURNAME_LETTERS));
        List<String> similar = new ArrayList<>(tokens);
        similar.set(tokens.size() - 1, stem + pick(SURNAME_ENDINGS));
        return String.join(" ", similar);
    }

    /** Typos past the first letter, which a reader rarely gets wrong. */
    private String swapped(String token) {
        int at = 1 + random.nextInt(token.length() - 2);
        return token.substring(0, at) + token.charAt(at + 1) + token.charAt(at) + token.substring(at + 2);
    }

    private String dropped(String token) {
        int at = 1 + random.nextInt(token.length() - 1);
        return token.substring(0, at) + token.substring(at + 1);
    }

    private String doubled(String token) {
        int at = 1 + random.nextInt(token.length() - 1);
        return token.substring(0, at) + token.charAt(at) + token.substring(at);
    }

    private static List<String> rotated(List<String> tokens) {
        List<String> rotated = new ArrayList<>();
        rotated.add(tokens.getLast());
        rotated.addAll(tokens.subList(0, tokens.size() - 1));
        return rotated;
    }

    private String withAnotherCompanyForm(List<String> tokens) {
        String text = String.join(" ", tokens);
        for (String form : COMPANY_FORMS) {
            if (text.endsWith(" " + form)) {
                return text.substring(0, text.length() - form.length() - 1);
            }
        }
        return text + " " + pick(COMPANY_FORMS);
    }

    private <T> T pick(List<T> choices) {
        return choices.get(random.nextInt(choices.size()));
    }
}
