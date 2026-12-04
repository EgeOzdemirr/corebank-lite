package io.github.egeozdemirr.corebank.notification.domain.notification;

import java.util.Objects;

/**
 * Where an account holder is reached. Contact details are personal data: {@code toString} shows neither of them, so
 * logging a contact by mistake leaks nothing.
 */
public record Contact(String emailAddress, String phoneNumber) {

    public Contact {
        Objects.requireNonNull(emailAddress, "emailAddress");
        Objects.requireNonNull(phoneNumber, "phoneNumber");
    }

    public String addressFor(Channel channel) {
        return switch (channel) {
            case EMAIL -> emailAddress;
            case SMS -> phoneNumber;
        };
    }

    @Override
    public String toString() {
        return "Contact[withheld]";
    }
}
