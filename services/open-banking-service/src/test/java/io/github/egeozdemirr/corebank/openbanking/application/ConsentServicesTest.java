package io.github.egeozdemirr.corebank.openbanking.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.openbanking.domain.consent.AccountId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.Consent;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentRules;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentScope;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.ConsentStatus;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.CustomerId;
import io.github.egeozdemirr.corebank.openbanking.domain.consent.TppClientId;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentAccountNotAvailableException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotFoundException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentStateTransitionException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ErrorCategory;
import io.github.egeozdemirr.corebank.openbanking.domain.payment.CustomerUserId;
import io.github.egeozdemirr.corebank.openbanking.support.FakeAccountDirectory;
import io.github.egeozdemirr.corebank.openbanking.support.InMemoryConsents;
import io.github.egeozdemirr.corebank.openbanking.support.MutableClock;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents;
import io.github.egeozdemirr.corebank.openbanking.support.RecordingConsentEvents.Published;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The consent use cases over in-memory ports: who may see and answer what, and which event each change publishes. */
class ConsentServicesTest {

    private static final Instant START = Instant.parse("2026-12-10T09:00:00Z");
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final TppClientId TPP = new TppClientId("synthetic-tpp");
    private static final TppClientId OTHER_TPP = new TppClientId("other-tpp");
    private static final CustomerId CUSTOMER = new CustomerId(UUID.fromString("c1000000-0000-4000-8000-000000000001"));
    private static final CustomerId OTHER_CUSTOMER =
            new CustomerId(UUID.fromString("c1000000-0000-4000-8000-000000000002"));

    private final MutableClock clock = new MutableClock(START);
    private final InMemoryConsents consents = new InMemoryConsents();
    private final RecordingConsentEvents events = new RecordingConsentEvents();
    private final FakeAccountDirectory accounts = new FakeAccountDirectory();
    private final ConsentRecorder recorder = new ConsentRecorder(consents, consents, events);
    private final ConsentQueryService queries = new ConsentQueryService(consents);
    private final RequestConsentService requests =
            new RequestConsentService(recorder, new ConsentRules(WINDOW, Duration.ofDays(90)), clock);
    private final ConsentAnswerService answers = new ConsentAnswerService(queries, recorder, accounts, clock);
    private final ExpireConsentsService expiry = new ExpireConsentsService(queries, recorder, clock);

    private final AccountId firstAccount = new AccountId(UUID.randomUUID());
    private final AccountId secondAccount = new AccountId(UUID.randomUUID());

    @BeforeEach
    void customerHasTwoOpenAccounts() {
        accounts.open(firstAccount, CUSTOMER);
        accounts.open(secondAccount, CUSTOMER);
    }

    @Test
    void request_isReceivedForTheAskingThirdParty_withoutAnEvent() {
        Consent consent = request();

        assertThat(consent.status()).isEqualTo(ConsentStatus.RECEIVED);
        assertThat(consent.request().tppClientId()).isEqualTo(TPP);
        assertThat(queries.getForTpp(consent.id(), TPP).status()).isEqualTo(ConsentStatus.RECEIVED);
        assertThat(events.published()).as("nothing is granted yet").isEmpty();
    }

    @Test
    void consent_isInvisibleToOtherThirdPartiesAndCustomers() {
        Consent consent = request();

        assertThatThrownBy(() -> queries.getForTpp(consent.id(), OTHER_TPP))
                .isInstanceOf(ConsentNotFoundException.class)
                .satisfies(failure -> assertThat(((ConsentNotFoundException) failure).category())
                        .isEqualTo(ErrorCategory.NOT_FOUND));
        assertThatThrownBy(() -> queries.getForCustomer(consent.id(), OTHER_CUSTOMER))
                .isInstanceOf(ConsentNotFoundException.class);
        assertThat(queries.listForCustomer(OTHER_CUSTOMER)).isEmpty();
        assertThat(queries.listForCustomer(CUSTOMER)).extracting(Consent::id).containsExactly(consent.id());
    }

    @Test
    void authorise_ofOpenAccountsOfTheCustomer_publishesConsentGrantedByTheCustomer() {
        Consent consent = request();

        Consent authorised = answers.authorise(consent.id(), CUSTOMER);

        assertThat(authorised.status()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(consents.findById(consent.id()).orElseThrow().status()).isEqualTo(ConsentStatus.AUTHORISED);
        Published published = events.published().getFirst();
        assertThat(published.event()).isInstanceOfSatisfying(ConsentGranted.class,
                granted -> assertThat(granted.accountIds()).containsExactly(firstAccount, secondAccount));
        assertThat(published.actor()).isEqualTo(new Actor(CUSTOMER.toString()));
    }

    @Test
    void authorise_byAnotherCustomer_isNotFound_andChangesNothing() {
        Consent consent = request();

        assertThatThrownBy(() -> answers.authorise(consent.id(), OTHER_CUSTOMER))
                .isInstanceOf(ConsentNotFoundException.class);
        assertThatThrownBy(() -> answers.reject(consent.id(), OTHER_CUSTOMER))
                .isInstanceOf(ConsentNotFoundException.class);
        assertThat(consents.findById(consent.id()).orElseThrow().status()).isEqualTo(ConsentStatus.RECEIVED);
        assertThat(events.published()).isEmpty();
    }

    @Test
    void authorise_ofAnAccountThatIsClosedForeignOrUnknown_isRefused() {
        AccountId closed = new AccountId(UUID.randomUUID());
        AccountId foreign = new AccountId(UUID.randomUUID());
        AccountId unknown = new AccountId(UUID.randomUUID());
        accounts.closed(closed, CUSTOMER);
        accounts.open(foreign, OTHER_CUSTOMER);

        for (AccountId account : List.of(closed, foreign, unknown)) {
            Consent consent = request(List.of(firstAccount, account));

            assertThatThrownBy(() -> answers.authorise(consent.id(), CUSTOMER))
                    .isInstanceOf(ConsentAccountNotAvailableException.class)
                    .hasMessageNotContaining(account.toString());
            assertThat(consents.findById(consent.id()).orElseThrow().status()).isEqualTo(ConsentStatus.RECEIVED);
        }
        assertThat(events.published()).isEmpty();
    }

    @Test
    void authorise_whileAccountServiceIsDown_changesNothing() {
        Consent consent = request();
        accounts.goDown();

        assertThatThrownBy(() -> answers.authorise(consent.id(), CUSTOMER))
                .isInstanceOf(AccountDirectoryUnavailableException.class)
                .satisfies(failure -> assertThat(((AccountDirectoryUnavailableException) failure).category())
                        .isEqualTo(ErrorCategory.UNAVAILABLE));
        assertThat(consents.findById(consent.id()).orElseThrow().status()).isEqualTo(ConsentStatus.RECEIVED);
    }

    @Test
    void reject_publishesConsentClosedByTheCustomer() {
        Consent consent = request();

        answers.reject(consent.id(), CUSTOMER);

        assertThat(closedEvent(0)).isEqualTo(new ConsentClosed(consent.id(), CUSTOMER, TPP, ConsentStatus.REJECTED,
                ConsentStatus.RECEIVED, START));
        assertThat(events.published().getFirst().actor()).isEqualTo(Actor.customer(CUSTOMER));
    }

    @Test
    void revoke_afterAuthorising_publishesGrantedThenClosed() {
        Consent consent = request();
        answers.authorise(consent.id(), CUSTOMER);
        clock.advance(Duration.ofDays(1));

        Consent revoked = answers.revoke(consent.id(), CUSTOMER);

        assertThat(revoked.status()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(closedEvent(1).reason()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(closedEvent(1).previousStatus()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(closedEvent(1).closedAt()).isEqualTo(START.plus(Duration.ofDays(1)));
    }

    @Test
    void revoke_ofAReceivedConsent_isAConflict() {
        Consent consent = request();

        assertThatThrownBy(() -> answers.revoke(consent.id(), CUSTOMER))
                .isInstanceOf(ConsentStateTransitionException.class);
        assertThat(events.published()).isEmpty();
    }

    @Test
    void expiry_closesDueConsentsAsTheSystemActor_andLeavesTheOthers() {
        Consent unanswered = request();
        Consent authorised = request();
        answers.authorise(authorised.id(), CUSTOMER);
        clock.advance(WINDOW);

        ExpiryRun run = expiry.expireDue(1);

        assertThat(run).isEqualTo(new ExpiryRun(1, 0));
        assertThat(consents.findById(unanswered.id()).orElseThrow().status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(consents.findById(authorised.id()).orElseThrow().status()).isEqualTo(ConsentStatus.AUTHORISED);
        Published published = events.published().getLast();
        assertThat(published.actor().principal()).isEqualTo("system:consent-expiry");
        assertThat(closedEvent(1).reason()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(closedEvent(1).previousStatus()).isEqualTo(ConsentStatus.RECEIVED);
    }

    @Test
    void expiry_readsBatchesUntilNothingIsDue() {
        for (int consent = 0; consent < 5; consent++) {
            request();
        }
        clock.advance(WINDOW);

        assertThat(expiry.expireDue(2).expired()).isEqualTo(5);
        assertThat(expiry.expireDue(2).expired()).isZero();
    }

    @Test
    void expiry_ofAConsentThatIsNoLongerDue_changesNothing() {
        Consent consent = request();
        clock.advance(WINDOW);
        answers.reject(consent.id(), CUSTOMER);

        assertThat(recorder.expireIfDue(consent.id(), clock.instant())).isFalse();
        assertThat(events.published()).hasSize(1);
    }

    @Test
    void expiry_ofAConsentChangedWhileReading_isCountedAndLeftForTheNextRun() {
        Consent consent = request();
        clock.advance(WINDOW);
        InMemoryConsents racing = new InMemoryConsents() {
            @Override
            public void update(Consent changed) {
                changeBehindTheReader(changed.id());
                super.update(changed);
            }
        };
        racing.add(consents.findById(consent.id()).orElseThrow());
        ConsentQueryService racingQueries = new ConsentQueryService(racing);
        ExpireConsentsService racingExpiry = new ExpireConsentsService(racingQueries,
                new ConsentRecorder(racing, racing, events), clock);

        assertThat(racingExpiry.expireDue(10)).isEqualTo(new ExpiryRun(0, 1));
    }

    @Test
    void expiry_needsAPositiveBatchSize() {
        assertThatThrownBy(() -> expiry.expireDue(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void caller_ofTheWrongKind_isAProgrammingError() {
        assertThatThrownBy(() -> Caller.ofTpp(TPP).requireCustomer()).isInstanceOf(IllegalStateException.class);
        Caller customer = Caller.ofCustomer(new CustomerLogin(CUSTOMER, new CustomerUserId("customer-login")));
        assertThatThrownBy(() -> customer.requireTpp()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(Caller.NEITHER::requireTpp).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void ownedAccount_isAvailableOnlyWhenOpenAndTheCustomers() {
        Iban iban = new Iban("TR039999900000000000000999");
        Currency lira = Currency.getInstance("TRY");
        assertThat(new OwnedAccount(firstAccount, CUSTOMER, true, iban, lira).isOpenAccountOf(CUSTOMER)).isTrue();
        assertThat(new OwnedAccount(firstAccount, CUSTOMER, false, iban, lira).isOpenAccountOf(CUSTOMER)).isFalse();
        assertThat(new OwnedAccount(firstAccount, CUSTOMER, true, iban, lira).isOpenAccountOf(OTHER_CUSTOMER))
                .isFalse();
    }

    private Consent request() {
        return request(List.of(firstAccount, secondAccount));
    }

    private Consent request(List<AccountId> accountIds) {
        return requests.request(new RequestConsentCommand(TPP, CUSTOMER,
                Set.of(ConsentScope.ACCOUNT_INFORMATION), accountIds, START.plus(Duration.ofDays(30))));
    }

    private ConsentClosed closedEvent(int index) {
        return (ConsentClosed) events.published().get(index).event();
    }
}
