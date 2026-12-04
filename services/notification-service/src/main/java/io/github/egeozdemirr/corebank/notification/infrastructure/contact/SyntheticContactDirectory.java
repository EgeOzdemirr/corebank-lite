package io.github.egeozdemirr.corebank.notification.infrastructure.contact;

import io.github.egeozdemirr.corebank.notification.application.port.ContactDirectory;
import io.github.egeozdemirr.corebank.notification.domain.notification.Contact;
import io.github.egeozdemirr.corebank.notification.domain.transfer.AccountId;
import org.springframework.stereotype.Component;

/**
 * Synthetic contact details derived from the account id, the same for the same account every time. There is no
 * customer data in P1 (customer-service is a skeleton), so no real address exists to look up.
 *
 * <p>Both values can never reach anyone: {@code .invalid} is reserved by RFC 2606 and never resolves, and country code
 * {@code +999} is not assigned to any country (ITU-T E.164).
 */
@Component
class SyntheticContactDirectory implements ContactDirectory {

    static final String EMAIL_DOMAIN = "@example.invalid";
    static final String PHONE_PREFIX = "+999";

    /** Subscriber digits after the prefix; {@link #SUBSCRIBER_NUMBERS} is ten to their power. */
    private static final int SUBSCRIBER_DIGITS = 9;
    private static final long SUBSCRIBER_NUMBERS = 1_000_000_000L;

    @Override
    public Contact contactOf(AccountId accountId) {
        return new Contact("account-" + accountId + EMAIL_DOMAIN, phoneNumberOf(accountId));
    }

    private static String phoneNumberOf(AccountId accountId) {
        long subscriber = Math.floorMod(accountId.value().getLeastSignificantBits(), SUBSCRIBER_NUMBERS);
        return PHONE_PREFIX + String.format("%0" + SUBSCRIBER_DIGITS + "d", subscriber);
    }
}
