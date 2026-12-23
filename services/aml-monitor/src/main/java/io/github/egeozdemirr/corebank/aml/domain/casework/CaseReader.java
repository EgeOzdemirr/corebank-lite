package io.github.egeozdemirr.corebank.aml.domain.casework;

import io.github.egeozdemirr.corebank.aml.domain.staff.StaffId;
import java.util.Objects;

/**
 * Someone who wants to open what a case protects.
 *
 * @param oversees whether their role lets them open it in every case, without working on it
 */
public record CaseReader(StaffId staff, boolean oversees) {

    public CaseReader {
        Objects.requireNonNull(staff, "staff");
    }
}
