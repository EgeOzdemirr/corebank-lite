package io.github.egeozdemirr.corebank.itgc.domain.review;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Why somebody keeps an access or wants it removed, in their own words. It is about a colleague's work, so it stays in
 * this service's database and enters no event or log; {@link #toString()} hides it.
 */
public record ReviewReason(String text) {

    /** Shorter text gives no reason. */
    public static final int MINIMUM_LENGTH = 10;
    public static final int MAXIMUM_LENGTH = 500;
    /** Nine digits in a row, grouped or not: a TCKN, an IBAN or a phone number. */
    private static final Pattern LONG_NUMBER = Pattern.compile("(?:\\d[ .-]?){9}");

    public ReviewReason {
        text = Objects.requireNonNull(text, "text").strip();
        if (text.length() < MINIMUM_LENGTH || text.length() > MAXIMUM_LENGTH) {
            throw AccessReviewException.reasonLength();
        }
        if (LONG_NUMBER.matcher(text).find()) {
            throw AccessReviewException.reasonWithPersonalNumber();
        }
    }

    @Override
    public String toString() {
        return "ReviewReason[hidden]";
    }
}
