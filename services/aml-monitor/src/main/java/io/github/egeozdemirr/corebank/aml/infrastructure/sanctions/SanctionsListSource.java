package io.github.egeozdemirr.corebank.aml.infrastructure.sanctions;

import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsList;
import io.github.egeozdemirr.corebank.aml.domain.sanctions.SanctionsSource;
import java.io.InputStream;

/**
 * Reads one publisher's list format (ADR-0031). Only what screening uses is read: the entry's id, whether it is a
 * person or an organisation, and its names; weak or low-quality aliases are left out, as the publishers advise.
 */
interface SanctionsListSource {

    SanctionsSource source();

    /** Reads a list, or throws {@code InvalidSanctionsListException} if it cannot be used as it is. */
    SanctionsList read(InputStream xml);
}
