package io.github.egeozdemirr.corebank.aml.domain.staff;

import io.github.egeozdemirr.corebank.aml.domain.party.PartyName;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.NameNormaliser;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Refuses a note that names a party it is about (ADR-0034): a note is readable for years after the parties are erased,
 * for auditors too. Names and note are normalised as in sanctions screening (ADR-0031), so case, Turkish letters,
 * titles and word order make no difference. Two neighbouring words of a name are enough, because a middle name is
 * easily left out; one word is not, unless it is the whole name, because many surnames are everyday words.
 */
public final class PartyNameCheck {

    /** How many neighbouring words of one name say who it is. */
    private static final int TELLING_WORDS = 2;
    /** A Turkish suffix on a name ({@code Yılmaz'ın}): from a word's last apostrophe to its end. */
    private static final Pattern SUFFIX = Pattern.compile("['’`ʼ]\\p{L}++(?!['’`ʼ])");

    private final NameNormaliser normaliser;

    public PartyNameCheck(NameNormaliser normaliser) {
        this.normaliser = Objects.requireNonNull(normaliser, "normaliser");
    }

    public void requireNoneIn(JustificationNote note, Collection<PartyName> parties) {
        List<List<String>> readings = List.of(normaliser.words(note.value()),
                normaliser.words(SUFFIX.matcher(note.value()).replaceAll("")));
        if (parties.stream().map(this::wordsOf).anyMatch(name -> readings.stream()
                .anyMatch(words -> contains(words, name)))) {
            throw InvalidNoteException.partyName();
        }
    }

    private Set<String> wordsOf(PartyName party) {
        return Set.copyOf(normaliser.words(party.value()));
    }

    private static boolean contains(List<String> words, Set<String> name) {
        int needed = Math.min(TELLING_WORDS, name.size());
        return needed > 0 && IntStream.rangeClosed(0, words.size() - needed)
                .mapToObj(start -> words.subList(start, start + needed))
                .anyMatch(together -> name.containsAll(together) && Set.copyOf(together).size() == needed);
    }
}
