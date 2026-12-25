package io.github.egeozdemirr.corebank.itgc.domain.control;

/** Why a control could not read what it tests. */
public enum UnavailableReason {
    /** The source refused the service's rights. */
    ACCESS_REFUSED,
    /** The source did not answer in time, or could not be reached. */
    NO_ANSWER,
    /** Keycloak gave out no token to ask with. */
    NO_TOKEN,
    /** The source answers but hides what the service must see, which would otherwise look like nothing to find. */
    OWN_RIGHTS_NOT_VISIBLE,
    /** The source answered something the service does not understand. */
    UNEXPECTED_ANSWER,
    /** The source keeps no record of what the test needs, not even of the service's own login a moment ago. */
    NOT_RECORDED,
    /** The source's records do not go back as far as the test must look. Time alone cures it. */
    OBSERVED_TOO_SHORT
}
