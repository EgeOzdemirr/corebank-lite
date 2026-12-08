package io.github.egeozdemirr.corebank.audit.domain.viewing;

import java.util.Arrays;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * How a value of an audited message is shown to an audit viewer (ADR-0021). The messages carry IBANs and names
 * (ADR-0001); a viewer checks what happened and who did it, which needs neither. An IBAN keeps its last four digits,
 * as in customer notifications, and a name the first letter of each part. A value is taken for an IBAN by its form as
 * well as by its field, so an IBAN is masked even under a field a later contract adds.
 */
public final class PersonalDataMask {

    private static final Pattern TURKISH_IBAN = Pattern.compile("TR[0-9]{24}");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final int VISIBLE_IBAN_DIGITS = 4;
    private static final String HIDDEN_IBAN = "TR** **** **** **** **** ** ";
    private static final String HIDDEN_VALUE = "****";
    private static final String HIDDEN_NAME_PART = "***";
    private static final String IBAN_FIELD_SUFFIX = "iban";
    private static final String NAME_FIELD_SUFFIX = "name";

    private PersonalDataMask() {
    }

    /**
     * The value as a viewer may see it.
     *
     * @param fieldName the name of the field holding the value, or of the array holding it; null at the top level
     */
    public static String mask(String fieldName, String value) {
        if (TURKISH_IBAN.matcher(value).matches()) {
            return HIDDEN_IBAN + value.substring(value.length() - VISIBLE_IBAN_DIGITS);
        }
        return maskedByField(fieldName, value);
    }

    private static String maskedByField(String fieldName, String value) {
        if (fieldEndsWith(fieldName, IBAN_FIELD_SUFFIX)) {
            return HIDDEN_VALUE;
        }
        if (fieldEndsWith(fieldName, NAME_FIELD_SUFFIX)) {
            return maskName(value);
        }
        return value;
    }

    private static String maskName(String name) {
        return Arrays.stream(WHITESPACE.split(name.strip()))
                .filter(part -> !part.isEmpty())
                .map(part -> part.substring(0, part.offsetByCodePoints(0, 1)) + HIDDEN_NAME_PART)
                .collect(Collectors.joining(" "));
    }

    private static boolean fieldEndsWith(String fieldName, String suffix) {
        return fieldName != null && fieldName.toLowerCase(Locale.ROOT).endsWith(suffix);
    }
}
