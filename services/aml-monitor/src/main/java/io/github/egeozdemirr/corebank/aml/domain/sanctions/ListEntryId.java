package io.github.egeozdemirr.corebank.aml.domain.sanctions;

import java.util.Objects;
import java.util.regex.Pattern;

/** An entry's identifier in its list: OFAC's uid, the UN's reference number, the EU's logical id. */
public record ListEntryId(String value) {

    private static final Pattern FORM = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._/-]{0,63}");

    public ListEntryId {
        Objects.requireNonNull(value, "value");
        if (!FORM.matcher(value).matches()) {
            throw new InvalidSanctionsListException("A list entry id must be 1 to 64 letters, digits or . _ / -");
        }
    }

    @Override
    public String toString() {
        return value;
    }
}
