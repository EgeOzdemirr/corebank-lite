package io.github.egeozdemirr.corebank.itgc.domain.control;

/**
 * Why a control could not read what it tests. The audit trail's event knows only the older reasons, so a finer one is
 * announced under the reason it belongs to ({@link #announcedAs()}).
 */
public enum UnavailableReason {
    /** The source refused the service's rights. */
    ACCESS_REFUSED,
    /** The source did not answer in time, or could not be reached. */
    NO_ANSWER,
    /** There is no token to ask with: Keycloak gave out none, or none is configured. */
    NO_TOKEN,
    /** The source answers but hides what the service must see, which would otherwise look like nothing to find. */
    OWN_RIGHTS_NOT_VISIBLE,
    /** The source answered something the service does not understand. */
    UNEXPECTED_ANSWER,
    /** The source keeps no record of what the test needs, not even of the service's own login a moment ago. */
    NOT_RECORDED,
    /** The source's records do not go back as far as the test must look. Time alone cures it. */
    OBSERVED_TOO_SHORT,
    /** The token the source is asked with has expired. */
    TOKEN_EXPIRED,
    /** The source answered as it answers anybody: it did not count the token, whatever it let the service see. */
    TOKEN_NOT_COUNTED,
    /** The source holds events this service has not read yet, so nobody can say what they show. */
    EVENTS_NOT_READ,
    /** The events are from before their publisher said what the test needs. Only a later audit period cures it. */
    NOT_PUBLISHED_YET,
    /** The source shows it only to those who may also change it, which a control may not. */
    NEEDS_WRITE_ACCESS,
    /** The source was read whole and held nothing in the audit period to test: no breach, and no proof of anything. */
    NOTHING_TO_TEST;

    /** The reason the event gives. */
    public UnavailableReason announcedAs() {
        return switch (this) {
            case TOKEN_EXPIRED, TOKEN_NOT_COUNTED -> ACCESS_REFUSED;
            case NEEDS_WRITE_ACCESS -> OWN_RIGHTS_NOT_VISIBLE;
            case EVENTS_NOT_READ -> NO_ANSWER;
            case NOT_PUBLISHED_YET, NOTHING_TO_TEST -> NOT_RECORDED;
            default -> this;
        };
    }

    /**
     * Whether somebody can do something about it. An alarm for what only time cures, for what must stay as it is, or
     * for a source with nothing in it would ring for good; the runs say so anyway.
     */
    public boolean callsForAction() {
        return this != OBSERVED_TOO_SHORT && this != NEEDS_WRITE_ACCESS && this != NOT_PUBLISHED_YET
                && this != NOTHING_TO_TEST;
    }
}
