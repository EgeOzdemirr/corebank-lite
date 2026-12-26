package io.github.egeozdemirr.corebank.openbanking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.AccountNotInConsentException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentAccountNotAvailableException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotFoundException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotValidException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentScopeMissingException;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountInformation;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryConsents;
import io.github.egeozdemirr.corebank.openbanking.support.MutableClock;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingInformationReads;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingInformationReads.Recorded;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Account information (ADR-0026): every read checks the consent and the account again, and is recorded. */
class AccountInformationServiceTest {

    private static final Instant START = Instant.parse("2026-12-10T09:00:00Z");
    private static final Duration VALIDITY = Duration.ofDays(30);
    private static final TppClientId TPP = new TppClientId("synthetic-tpp");
    private static final TppClientId OTHER_TPP = new TppClientId("other-tpp");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("c1000000-0000-4000-8000-000000000001"));
    private static final CustomerId OTHER_CUSTOMER =
            new CustomerId(UUID.fromString("c1000000-0000-4000-8000-000000000002"));
    private static final PageRequest FIRST_PAGE = new PageRequest(0, 20);

    private final MutableClock clock = new MutableClock(START);
    private final InMemoryConsents consents = new InMemoryConsents();
    private final FakeAccountDirectory accounts = new FakeAccountDirectory();
    private final FakeAccountInformation ledger = new FakeAccountInformation();
    private final RecordingInformationReads reads = new RecordingInformationReads();
    private final ConsentRecorder recorder = new ConsentRecorder(consents, consents, new RecordingConsentEvents());
    private final ConsentQueryService queries = new ConsentQueryService(consents);
    private final RequestConsentService requests =
            new RequestConsentService(recorder, new ConsentRules(Duration.ofMinutes(15), Duration.ofDays(90)), clock);
    private final ConsentAnswerService answers = new ConsentAnswerService(queries, recorder, accounts, clock);
    private final AccountInformationService information =
            new AccountInformationService(queries, accounts, ledger,
                    new InformationReadRecorder(reads, (resource, outcome) -> { }, clock), clock);

    private final AccountId firstAccount = new AccountId(UUID.randomUUID());
    private final AccountId secondAccount = new AccountId(UUID.randomUUID());

    @BeforeEach
    void customerHasTwoOpenAccountsWithMoney() {
        accounts.open(firstAccount, CUSTOMER);
        accounts.open(secondAccount, CUSTOMER);
        ledger.holds(firstAccount, "120.00", START);
        ledger.holds(secondAccount, "5.50", START);
    }

    @Test
    void accounts_areTheConsentsOpenAccountsWithIbanAndCurrency() {
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        List<OwnedAccount> listed = information.accounts(consent, TPP);

        assertThat(listed).extracting(OwnedAccount::id).containsExactly(firstAccount, secondAccount);
        assertThat(listed.getFirst().iban()).isEqualTo(accounts.ibanOf(firstAccount));
        assertThat(listed.getFirst().currency().getCurrencyCode()).isEqualTo("TRY");
        assertThat(reads.recorded()).containsExactly(new Recorded(
                new InformationRead(TPP, consent, Optional.of(CUSTOMER), InformationResource.ACCOUNTS,
                        List.of(firstAccount, secondAccount)),
                InformationRead.SERVED));
    }

    @Test
    void balanceAndTransactions_areReadFromAccountServiceForEachRequest() {
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));
        PageRequest secondPage = new PageRequest(1, 5);

        AccountBalance balance = information.balance(consent, TPP, firstAccount);
        EntryPage entries = information.transactions(consent, TPP, firstAccount, secondPage);

        assertThat(balance.balance().value()).isEqualByComparingTo("120.00");
        assertThat(entries.entries()).singleElement().satisfies(entry -> {
            assertThat(entry.direction()).isEqualTo(EntryDirection.CREDIT);
            assertThat(entry.amount().value()).isEqualByComparingTo("120.00");
        });
        assertThat(ledger.pagesAsked()).containsExactly(secondPage);
        assertThat(reads.recorded()).extracting(Recorded::outcome)
                .containsExactly(InformationRead.SERVED, InformationRead.SERVED);
        assertThat(reads.recorded()).extracting(recorded -> recorded.read().resource())
                .containsExactly(InformationResource.BALANCE, InformationResource.TRANSACTIONS);
        assertThat(reads.recorded()).extracting(recorded -> recorded.read().accounts())
                .containsOnly(List.of(firstAccount));
    }

    /**
     * Ownership and status are asked again on every read: an account closed after the grant is refused and no
     * longer listed, while the consent's other account is still read.
     */
    @Test
    void accountClosedAfterTheGrant_isRefusedWhileTheOtherAccountIsStillRead() {
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        accounts.closed(firstAccount, CUSTOMER);

        assertThatThrownBy(() -> information.balance(consent, TPP, firstAccount))
                .isInstanceOf(ConsentAccountNotAvailableException.class);
        assertThatThrownBy(() -> information.transactions(consent, TPP, firstAccount, FIRST_PAGE))
                .isInstanceOf(ConsentAccountNotAvailableException.class);
        assertThat(information.accounts(consent, TPP)).extracting(OwnedAccount::id).containsExactly(secondAccount);
        assertThat(information.balance(consent, TPP, secondAccount).balance().value()).isEqualByComparingTo("5.50");
        assertThat(reads.recorded()).extracting(recorded -> recorded.read().accounts()).containsExactly(
                List.of(firstAccount), List.of(firstAccount), List.of(secondAccount), List.of(secondAccount));
    }

    @Test
    void accountNowSomeoneElses_isRefusedLikeAClosedOne() {
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        accounts.open(firstAccount, OTHER_CUSTOMER);

        assertThatThrownBy(() -> information.balance(consent, TPP, firstAccount))
                .isInstanceOf(ConsentAccountNotAvailableException.class);
        assertThat(information.accounts(consent, TPP)).extracting(OwnedAccount::id).containsExactly(secondAccount);
    }

    @Test
    void anotherThirdPartysConsent_doesNotExistForIt() {
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        assertThatThrownBy(() -> information.accounts(consent, OTHER_TPP))
                .isInstanceOf(ConsentNotFoundException.class);
        assertThat(reads.recorded()).singleElement().satisfies(recorded -> {
            assertThat(recorded.outcome()).isEqualTo("CONSENT_NOT_FOUND");
            assertThat(recorded.read().tpp()).isEqualTo(OTHER_TPP);
            assertThat(recorded.read().customer()).as("not the third party's to know").isEmpty();
        });
    }

    /** No record, no answer: a read the audit trail would never show must not happen (ADR-0026). */
    @Test
    void readThatCannotBeRecorded_isNotAnswered() {
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        reads.storeNothing();

        assertThatThrownBy(() -> information.accounts(consent, TPP)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> information.balance(consent, TPP, firstAccount))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void consentWithoutAccountInformation_isForbidden() {
        ConsentId consent = authorised(Set.of(ConsentScope.PAYMENT_INITIATION));

        assertThatThrownBy(() -> information.balance(consent, TPP, firstAccount))
                .isInstanceOf(ConsentScopeMissingException.class);
        assertThat(reads.recorded()).extracting(Recorded::outcome).containsExactly("CONSENT_SCOPE_MISSING");
    }

    @Test
    void unansweredRevokedOrOutdatedConsent_allowsNoRead() {
        ConsentId received = requested(Set.of(ConsentScope.ACCOUNT_INFORMATION));
        ConsentId revoked = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));
        answers.revoke(revoked, CUSTOMER);
        ConsentId outdated = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        clock.advance(VALIDITY);

        for (ConsentId consent : List.of(received, revoked, outdated)) {
            assertThatThrownBy(() -> information.accounts(consent, TPP))
                    .isInstanceOf(ConsentNotValidException.class);
        }
        assertThat(reads.recorded()).extracting(Recorded::outcome).containsOnly("CONSENT_NOT_VALID");
    }

    @Test
    void accountOutsideTheConsent_isNotFoundEvenIfItIsTheCustomers() {
        AccountId notConsented = new AccountId(UUID.randomUUID());
        accounts.open(notConsented, CUSTOMER);
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        assertThatThrownBy(() -> information.balance(consent, TPP, notConsented))
                .isInstanceOf(AccountNotInConsentException.class);
        assertThat(reads.recorded()).extracting(Recorded::outcome).containsExactly("ACCOUNT_NOT_FOUND");
    }

    @Test
    void accountServiceDown_refusesTheReadAsUnavailable() {
        ConsentId consent = authorised(Set.of(ConsentScope.ACCOUNT_INFORMATION));

        ledger.goDown();

        assertThatThrownBy(() -> information.balance(consent, TPP, firstAccount))
                .isInstanceOf(AccountDirectoryUnavailableException.class);
        assertThat(reads.recorded()).extracting(Recorded::outcome).containsExactly("ACCOUNT_SERVICE_UNAVAILABLE");
    }

    /** account-service no longer knows the account between the lookup and the read: refused, never a 500. */
    @Test
    void accountGoneBetweenLookupAndRead_isNotAvailable() {
        AccountId withoutLedger = new AccountId(UUID.randomUUID());
        accounts.open(withoutLedger, CUSTOMER);
        ConsentId consent = authorisedFor(List.of(withoutLedger), Set.of(ConsentScope.ACCOUNT_INFORMATION));

        assertThatThrownBy(() -> information.balance(consent, TPP, withoutLedger))
                .isInstanceOf(ConsentAccountNotAvailableException.class);
        assertThatThrownBy(() -> information.transactions(consent, TPP, withoutLedger, FIRST_PAGE))
                .isInstanceOf(ConsentAccountNotAvailableException.class);
    }

    private ConsentId authorised(Set<ConsentScope> scopes) {
        return authorisedFor(List.of(firstAccount, secondAccount), scopes);
    }

    private ConsentId authorisedFor(List<AccountId> consented, Set<ConsentScope> scopes) {
        ConsentId consent = requested(consented, scopes);
        answers.authorise(consent, CUSTOMER);
        return consent;
    }

    private ConsentId requested(Set<ConsentScope> scopes) {
        return requested(List.of(firstAccount, secondAccount), scopes);
    }

    private ConsentId requested(List<AccountId> consented, Set<ConsentScope> scopes) {
        Consent consent = requests.request(new RequestConsentCommand(TPP, CUSTOMER, scopes, consented,
                START.plus(VALIDITY)));
        return consent.id();
    }
}
