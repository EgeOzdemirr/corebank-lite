package io.github.egeozdemirr.corebank.aml.domain.sanctions;

/** The sanctions lists screened against, each read in its publisher's own XML format (ADR-0031). */
public enum SanctionsSource {
    /** OFAC's Specially Designated Nationals list, SDN.XML. */
    OFAC_SDN,
    /** The UN Security Council's consolidated list, consolidated.xml. */
    UN_CONSOLIDATED,
    /** The EU's consolidated financial sanctions list (FSF), its full XML export. */
    EU_FSF
}
