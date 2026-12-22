package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.alert.AlertId;
import io.github.egeozdemirr.corebank.aml.domain.whitelist.WhitelistSubject;
import java.util.Optional;

/** What a stored sanctions alert gives a whitelist proposal: its match and the listed entry as it was then. */
public interface WhitelistSubjects {

    Optional<WhitelistSubject> ofAlert(AlertId alert);
}
