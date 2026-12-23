package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Normalises a name for screening (ADR-0031), the same way on every JVM whatever its default locale:
 * <ol>
 *   <li>NFKC, so compatibility forms (full-width letters, ligatures) become their plain letters;</li>
 *   <li>Turkish letters by an explicit table ({@code İ I ı i} to {@code i}, {@code ş} to {@code s}, {@code ğ} to
 *       {@code g}, {@code ü} to {@code u}, {@code ö} to {@code o}, {@code ç} to {@code c}, circumflexes dropped),
 *       everything else by {@link Character#toLowerCase(int)}, which ignores the locale; {@code String.toLowerCase()}
 *       would turn {@code I} into {@code ı} under a Turkish default locale and {@code İ} into two characters under
 *       the root locale;</li>
 *   <li>other diacritics removed, apostrophes dropped, every other character that is neither a letter nor a digit a
 *       space;</li>
 *   <li>transliterations folded: {@code sh} to {@code s}, {@code ch} to {@code c}, {@code gh} to {@code g},
 *       {@code dj} to {@code c}, as a Turkish name is often written in English or French;</li>
 *   <li>configured titles and company suffixes left out wherever they stand as whole tokens;</li>
 *   <li>tokens sorted, so the order of given names and surname does not matter.</li>
 * </ol>
 */
public final class NameNormaliser {

    private static final Map<Integer, String> TURKISH_LETTERS = Map.ofEntries(
            Map.entry((int) 'İ', "i"), Map.entry((int) 'I', "i"), Map.entry((int) 'ı', "i"),
            Map.entry((int) 'Ş', "s"), Map.entry((int) 'ş', "s"), Map.entry((int) 'Ğ', "g"), Map.entry((int) 'ğ', "g"),
            Map.entry((int) 'Ü', "u"), Map.entry((int) 'ü', "u"), Map.entry((int) 'Ö', "o"), Map.entry((int) 'ö', "o"),
            Map.entry((int) 'Ç', "c"), Map.entry((int) 'ç', "c"), Map.entry((int) 'Â', "a"), Map.entry((int) 'â', "a"),
            Map.entry((int) 'Î', "i"), Map.entry((int) 'î', "i"), Map.entry((int) 'Û', "u"), Map.entry((int) 'û', "u"));
    private static final List<Map.Entry<String, String>> TRANSLITERATIONS = List.of(
            Map.entry("sh", "s"), Map.entry("ch", "c"), Map.entry("gh", "g"), Map.entry("dj", "c"));
    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern APOSTROPHES = Pattern.compile("['’`ʼ]");
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern SPACE = Pattern.compile(" ");

    /** Ignored phrases as token sequences, longest first, so "ltd sti" is left out before "ltd". */
    private final List<List<String>> ignoredPhrases;

    public NameNormaliser(List<String> ignoredWords) {
        Objects.requireNonNull(ignoredWords, "ignoredWords");
        this.ignoredPhrases = ignoredWords.stream()
                .map(NameNormaliser::foldedTokens)
                .filter(phrase -> !phrase.isEmpty())
                .distinct()
                .sorted(Comparator.comparingInt(List<String>::size).reversed())
                .toList();
    }

    public NormalisedName normalise(String name) {
        return new NormalisedName(words(name).stream().sorted().toList());
    }

    /** The words of a text folded as those of a name are, titles and company suffixes left out, in their order. */
    public List<String> words(String text) {
        Objects.requireNonNull(text, "text");
        return withoutIgnoredPhrases(foldedTokens(text));
    }

    private static List<String> foldedTokens(String name) {
        String folded = withoutDiacritics(lowerCase(Normalizer.normalize(name, Normalizer.Form.NFKC)));
        String spaced = SEPARATORS.matcher(APOSTROPHES.matcher(folded).replaceAll("")).replaceAll(" ").strip();
        if (spaced.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(SPACE.split(spaced)).map(NameNormaliser::transliterated).toList();
    }

    private static String lowerCase(String name) {
        StringBuilder lower = new StringBuilder(name.length());
        name.codePoints().forEach(codePoint -> {
            String turkish = TURKISH_LETTERS.get(codePoint);
            if (turkish == null) {
                lower.appendCodePoint(Character.toLowerCase(codePoint));
            } else {
                lower.append(turkish);
            }
        });
        return lower.toString();
    }

    private static String withoutDiacritics(String name) {
        return COMBINING_MARKS.matcher(Normalizer.normalize(name, Normalizer.Form.NFD)).replaceAll("");
    }

    private static String transliterated(String token) {
        String folded = token;
        for (Map.Entry<String, String> transliteration : TRANSLITERATIONS) {
            folded = folded.replace(transliteration.getKey(), transliteration.getValue());
        }
        return folded;
    }

    private List<String> withoutIgnoredPhrases(List<String> tokens) {
        List<String> kept = new ArrayList<>(tokens.size());
        int index = 0;
        while (index < tokens.size()) {
            int ignored = ignoredLengthAt(tokens, index);
            if (ignored == 0) {
                kept.add(tokens.get(index));
                index++;
            } else {
                index += ignored;
            }
        }
        return kept;
    }

    private int ignoredLengthAt(List<String> tokens, int index) {
        for (List<String> phrase : ignoredPhrases) {
            int end = index + phrase.size();
            if (end <= tokens.size() && tokens.subList(index, end).equals(phrase)) {
                return phrase.size();
            }
        }
        return 0;
    }
}
