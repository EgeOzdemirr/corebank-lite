package io.github.egeozdemirr.corebank.notification.infrastructure.contact;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.notification.domain.notification.Contact;
import io.github.egeozdemirr.corebank.notification.domain.transfer.AccountId;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SyntheticContactDirectoryTest {

    private final SyntheticContactDirectory directory = new SyntheticContactDirectory();

    /** Addresses that can never reach a real person: a reserved domain and an unassigned country code. */
    @Test
    void contact_isSyntheticAndUnreachable() {
        AccountId account = new AccountId(UUID.fromString("0b6c3c1e-8f7a-4d2b-9c1a-5e4f3a2b1c0d"));

        Contact contact = directory.contactOf(account);

        assertThat(contact.emailAddress()).isEqualTo("account-" + account + "@example.invalid");
        assertThat(contact.phoneNumber()).startsWith("+999").hasSize(13).matches("\\+999[0-9]{9}");
    }

    @Test
    void contact_isTheSameForTheSameAccount() {
        AccountId account = new AccountId(UUID.randomUUID());
        AccountId other = new AccountId(UUID.fromString("00000000-0000-0000-8000-000000000000"));

        assertThat(directory.contactOf(account)).usingRecursiveComparison().isEqualTo(directory.contactOf(account));
        assertThat(directory.contactOf(other).phoneNumber()).matches("\\+999[0-9]{9}");
    }
}
