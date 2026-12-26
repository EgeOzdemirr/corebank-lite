package io.github.egeozdemirr.corebank.audit.domain.identity;

import java.util.regex.Pattern;

/**
 * Lets only codes and ids into a record. Some fields of the identity provider's events repeat what somebody typed or
 * what a directory calls a person; whatever does not look like a code is withheld, and the record says so.
 */
final class SafeText {

    static final String WITHHELD = "withheld";

    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9_.-]{1,100}");
    private static final Pattern PATH = Pattern.compile("[A-Za-z0-9_./-]{1,300}");
    private static final Pattern ID = Pattern.compile("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");

    private SafeText() {
    }

    static String code(String text) {
        return matching(CODE, text);
    }

    static String path(String text) {
        return matching(PATH, text);
    }

    /** An account from a federated directory has an id that ends with the person's user name. */
    static String accountId(String text) {
        return matching(ID, text);
    }

    private static String matching(Pattern format, String text) {
        return text == null || format.matcher(text).matches() ? text : WITHHELD;
    }
}
