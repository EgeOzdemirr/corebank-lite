package io.github.egeozdemirr.corebank.aml.application;

import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerId;
import io.github.egeozdemirr.corebank.aml.domain.risk.CustomerAlert;
import java.util.List;

/** The stored alerts, by the customer whose accounts they are on (ADR-0028). */
public interface ScoredAlerts {

    /** Customers with at least one alert on an account whose opening is known, in id order. */
    List<CustomerId> customersWithAlerts();

    /** Every alert on the customer's accounts, each with its rule version's weight and its sanctions match, if any. */
    List<CustomerAlert> alertsOf(CustomerId customer);

    /** Alerts on accounts whose opening is not known (yet): they count towards no customer's score. */
    long countWithoutCustomer();
}
