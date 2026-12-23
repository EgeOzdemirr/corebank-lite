package io.github.egeozdemirr.corebank.aml.domain.staff;

import java.util.regex.Pattern;

/**
 * Finds IBANs and TCKNs in free text (ADR-0030), so that a note never becomes a second copy of them. A TCKN counts only
 * with valid check digits, or any eleven-digit reference would be refused. IBANs of other countries are found when
 * written without spaces.
 */
final class PersonalNumbers {

    private static final Pattern TURKISH_IBAN = Pattern.compile("(?i)TR\\d{2}(?: ?\\d){22}");
    private static final Pattern COMPACT_IBAN = Pattern.compile("\\b[A-Z]{2}\\d{2}[A-Z0-9]{11,30}\\b");
    private static final Pattern ELEVEN_DIGITS = Pattern.compile("(?<!\\d)[1-9]\\d{10}(?!\\d)");
    private static final int DECIMAL = 10;
    private static final int WEIGHT_OF_ODD_POSITIONS = 7;
    private static final int PAIRED_DIGITS = 9;
    private static final int EVERY_OTHER = 2;
    private static final int TENTH = 9;
    private static final int ELEVENTH = 10;

    private PersonalNumbers() {
    }

    static boolean appearIn(String text) {
        return TURKISH_IBAN.matcher(text).find() || COMPACT_IBAN.matcher(text).find()
                || ELEVEN_DIGITS.matcher(text).results().anyMatch(digits -> isTckn(digits.group()));
    }

    /** The tenth digit is (7 x odd positions - even positions) mod 10, the eleventh the first ten's sum mod 10. */
    private static boolean isTckn(String digits) {
        int[] values = digits.chars().map(Character::getNumericValue).toArray();
        int odd = 0;
        int even = 0;
        for (int position = 0; position < PAIRED_DIGITS; position += EVERY_OTHER) {
            odd += values[position];
        }
        for (int position = 1; position < PAIRED_DIGITS; position += EVERY_OTHER) {
            even += values[position];
        }
        int tenth = Math.floorMod(odd * WEIGHT_OF_ODD_POSITIONS - even, DECIMAL);
        return values[TENTH] == tenth && values[ELEVENTH] == (odd + even + tenth) % DECIMAL;
    }
}
