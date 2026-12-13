package io.github.egeozdemirr.corebank.openbanking.domain.consent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentClosed;
import io.github.egeozdemirr.corebank.openbanking.domain.event.ConsentGranted;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentNotValidException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentScopeMissingException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ConsentStateTransitionException;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.ErrorCategory;
import io.github.egeozdemirr.corebank.openbanking.domain.exception.InvalidConsentException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ConsentTest {

    private static final Instant NOW = Instant.parse("2026-12-10T09:00:00Z");
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final Duration MAXIMUM_VALIDITY = Duration.ofDays(90);
    private static final ConsentRules RULES = new ConsentRules(WINDOW, MAXIMUM_VALIDITY);
    private static final Instant VALID_UNTIL = NOW.plus(Duration.ofDays(30));
    private static final Instant WITHIN_WINDOW = NOW.plus(WINDOW).minusSeconds(1);
    private static final Instant WINDOW_END = NOW.plus(WINDOW);

    private final AccountId firstAccount = new AccountId(UUID.randomUUID());
    private final AccountId secondAccount = new AccountId(UUID.randomUUID());

    @Test
    void received_waitsForTheCustomerUntilTheEndOfTheConfiguredWindow() {
        Consent consent = received();

        assertThat(consent.status()).isEqualTo(ConsentStatus.RECEIVED);
        assertThat(consent.receivedAt()).isEqualTo(NOW);
        assertThat(consent.authorisationDeadline()).isEqualTo(WINDOW_END);
        assertThat(consent.version()).isZero();
    }

    @Test
    void validity_mustOutlastTheAuthorisationWindow() {
        assertThatThrownBy(() -> Consent.receive(ConsentId.newId(), request(WINDOW_END), RULES, NOW))
                .isInstanceOf(InvalidConsentException.class)
                .hasMessageContaining("authorisation window");
    }

    @Test
    void validity_isAtMostTheMaximum() {
        Instant tooLate = NOW.plus(MAXIMUM_VALIDITY).plusSeconds(1);

        assertThatThrownBy(() -> Consent.receive(ConsentId.newId(), request(tooLate), RULES, NOW))
                .isInstanceOf(InvalidConsentException.class)
                .hasMessageContaining("90 days");
    }

    @Test
    void validity_ofExactlyTheMaximum_isAccepted() {
        Consent consent = Consent.receive(ConsentId.newId(), request(NOW.plus(MAXIMUM_VALIDITY)), RULES, NOW);

        assertThat(consent.request().validUntil()).isEqualTo(NOW.plus(MAXIMUM_VALIDITY));
    }

    @Test
    void authorise_withinTheWindow_grantsTheConsentWithItsIdentifiersOnly() {
        Consent consent = received();

        ConsentGranted granted = consent.authorise(WITHIN_WINDOW);

        assertThat(consent.status()).isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(consent.statusChangedAt()).isEqualTo(WITHIN_WINDOW);
        assertThat(granted.consentId()).isEqualTo(consent.id());
        assertThat(granted.customerId()).isEqualTo(consent.request().customerId());
        assertThat(granted.tppClientId()).isEqualTo(new TppClientId("synthetic-tpp"));
        assertThat(granted.scopes()).containsExactly(ConsentScope.ACCOUNT_INFORMATION, ConsentScope.PAYMENT_INITIATION);
        assertThat(granted.accountIds()).containsExactly(firstAccount, secondAccount);
        assertThat(granted.validUntil()).isEqualTo(VALID_UNTIL);
        assertThat(granted.grantedAt()).isEqualTo(WITHIN_WINDOW);
    }

    @Test
    void authorise_afterTheWindow_isRefused() {
        Consent consent = received();

        assertThatThrownBy(() -> consent.authorise(WINDOW_END))
                .isInstanceOf(ConsentStateTransitionException.class)
                .hasMessageContaining("authorisation window has passed");
        assertThat(consent.status()).isEqualTo(ConsentStatus.RECEIVED);
    }

    @Test
    void reject_endsAReceivedConsent() {
        Consent consent = received();

        ConsentClosed closed = consent.reject(WITHIN_WINDOW);

        assertThat(consent.status()).isEqualTo(ConsentStatus.REJECTED);
        assertThat(consent.statusChangedAt()).isEqualTo(WITHIN_WINDOW);
        assertThat(closed).isEqualTo(new ConsentClosed(consent.id(), customer(), consent.request().tppClientId(),
                ConsentStatus.REJECTED, ConsentStatus.RECEIVED, WITHIN_WINDOW));
    }

    @Test
    void revoke_endsAnAuthorisedConsent() {
        Consent consent = authorised();

        ConsentClosed closed = consent.revoke(VALID_UNTIL.minusSeconds(1));

        assertThat(consent.status()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(closed.reason()).isEqualTo(ConsentStatus.REVOKED);
        assertThat(closed.previousStatus()).as("the third party had access until now")
                .isEqualTo(ConsentStatus.AUTHORISED);
        assertThat(closed.closedAt()).isEqualTo(VALID_UNTIL.minusSeconds(1));
    }

    @Test
    void revoke_ofAReceivedConsent_isRefused() {
        Consent consent = received();

        assertThatThrownBy(() -> consent.revoke(WITHIN_WINDOW))
                .isInstanceOf(ConsentStateTransitionException.class)
                .satisfies(failure -> assertThat(((ConsentStateTransitionException) failure).category())
                        .isEqualTo(ErrorCategory.CONFLICT));
    }

    @Test
    void expire_ofAReceivedConsent_onlyOnceItsWindowHasPassed() {
        Consent consent = received();

        assertThat(consent.isDueToExpire(WITHIN_WINDOW)).isFalse();
        assertThatThrownBy(() -> consent.expire(WITHIN_WINDOW)).isInstanceOf(ConsentStateTransitionException.class);

        ConsentClosed closed = consent.expire(WINDOW_END);

        assertThat(consent.status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(closed.reason()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(closed.previousStatus()).isEqualTo(ConsentStatus.RECEIVED);
    }

    @Test
    void expire_ofAnAuthorisedConsent_onlyOnceItsValidityHasPassed() {
        Consent consent = authorised();

        assertThat(consent.isDueToExpire(VALID_UNTIL.minusSeconds(1))).isFalse();
        assertThat(consent.isDueToExpire(VALID_UNTIL)).isTrue();

        ConsentClosed closed = consent.expire(VALID_UNTIL);

        assertThat(consent.status()).isEqualTo(ConsentStatus.EXPIRED);
        assertThat(closed.previousStatus()).isEqualTo(ConsentStatus.AUTHORISED);
    }

    @Test
    void belongsTo_onlyTheCustomerAskedAndWasRequestedBy_onlyTheAskingThirdParty() {
        Consent consent = received();

        assertThat(consent.belongsTo(customer())).isTrue();
        assertThat(consent.belongsTo(new CustomerId(UUID.randomUUID()))).isFalse();
        assertThat(consent.wasRequestedBy(new TppClientId("synthetic-tpp"))).isTrue();
        assertThat(consent.wasRequestedBy(new TppClientId("other-tpp"))).isFalse();
    }

    @Test
    void closedEvent_goesFromAnOpenStatusIntoAFinalOne() {
        ConsentId id = ConsentId.newId();
        TppClientId tpp = new TppClientId("synthetic-tpp");

        assertThatThrownBy(() -> new ConsentClosed(id, customer(), tpp, ConsentStatus.AUTHORISED,
                ConsentStatus.RECEIVED, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConsentClosed(id, customer(), tpp, ConsentStatus.EXPIRED,
                ConsentStatus.REVOKED, NOW)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void finalConsents_neverChangeAgain() {
        Consent rejected = received();
        rejected.reject(WITHIN_WINDOW);
        Consent revoked = authorised();
        revoked.revoke(WITHIN_WINDOW);
        Consent expired = authorised();
        expired.expire(VALID_UNTIL);
        Instant later = VALID_UNTIL.plus(Duration.ofDays(1));

        for (Consent consent : List.of(rejected, revoked, expired)) {
            assertThat(consent.isDueToExpire(later)).isFalse();
            assertThatThrownBy(() -> consent.authorise(WITHIN_WINDOW))
                    .isInstanceOf(ConsentStateTransitionException.class);
            assertThatThrownBy(() -> consent.reject(WITHIN_WINDOW)).isInstanceOf(ConsentStateTransitionException.class);
            assertThatThrownBy(() -> consent.revoke(WITHIN_WINDOW)).isInstanceOf(ConsentStateTransitionException.class);
            assertThatThrownBy(() -> consent.expire(later)).isInstanceOf(ConsentStateTransitionException.class);
        }
    }

    @Test
    void authorise_twice_isRefused() {
        Consent consent = authorised();

        assertThatThrownBy(() -> consent.authorise(WITHIN_WINDOW))
                .isInstanceOf(ConsentStateTransitionException.class)
                .hasMessage("A AUTHORISED consent cannot become AUTHORISED");
    }

    @Test
    void request_withoutScope_isRefused() {
        assertThatThrownBy(() -> ConsentRequest.of(customer(), new TppClientId("synthetic-tpp"), Set.of(),
                List.of(firstAccount), VALID_UNTIL))
                .isInstanceOf(InvalidConsentException.class)
                .hasMessageContaining("scope");
    }

    @Test
    void request_withoutAccount_isRefused() {
        assertThatThrownBy(() -> ConsentRequest.of(customer(), new TppClientId("synthetic-tpp"),
                Set.of(ConsentScope.ACCOUNT_INFORMATION), List.of(), VALID_UNTIL))
                .isInstanceOf(InvalidConsentException.class)
                .hasMessageContaining("at least one account");
    }

    @Test
    void request_withAnAccountTwice_isRefused() {
        assertThatThrownBy(() -> ConsentRequest.of(customer(), new TppClientId("synthetic-tpp"),
                Set.of(ConsentScope.ACCOUNT_INFORMATION), List.of(firstAccount, firstAccount), VALID_UNTIL))
                .isInstanceOf(InvalidConsentException.class)
                .hasMessageContaining("once");
    }

    @Test
    void tppClientId_mustBeAKeycloakClientId() {
        assertThat(new TppClientId("tpp-1").value()).isEqualTo("tpp-1");
        for (String invalid : new String[] {null, "", "-tpp", "Tpp", "tpp_1", "t".repeat(64)}) {
            assertThatThrownBy(() -> new TppClientId(invalid)).isInstanceOf(InvalidConsentException.class);
        }
    }

    @Test
    void accountInformation_isAllowedOnlyWhileAuthorisedAndValid() {
        Consent consent = authorised();

        consent.requireAccess(ConsentScope.ACCOUNT_INFORMATION, VALID_UNTIL.minusSeconds(1));
        assertThatThrownBy(() -> consent.requireAccess(ConsentScope.ACCOUNT_INFORMATION, VALID_UNTIL))
                .isInstanceOf(ConsentNotValidException.class)
                .satisfies(failure -> assertThat(((ConsentNotValidException) failure).category())
                        .isEqualTo(ErrorCategory.FORBIDDEN));
        assertThatThrownBy(() -> received().requireAccess(ConsentScope.ACCOUNT_INFORMATION, NOW))
                .isInstanceOf(ConsentNotValidException.class);
        consent.revoke(NOW);
        assertThatThrownBy(() -> consent.requireAccess(ConsentScope.ACCOUNT_INFORMATION, NOW))
                .isInstanceOf(ConsentNotValidException.class);
    }

    @Test
    void accountInformation_needsItsScope() {
        Consent paymentsOnly = Consent.receive(ConsentId.newId(), ConsentRequest.of(customer(),
                new TppClientId("synthetic-tpp"), Set.of(ConsentScope.PAYMENT_INITIATION),
                List.of(firstAccount), VALID_UNTIL), RULES, NOW);
        paymentsOnly.authorise(NOW);

        assertThatThrownBy(() -> paymentsOnly.requireAccess(ConsentScope.ACCOUNT_INFORMATION, NOW))
                .isInstanceOf(ConsentScopeMissingException.class)
                .satisfies(failure -> assertThat(((ConsentScopeMissingException) failure).errorCode())
                        .isEqualTo("CONSENT_SCOPE_MISSING"));
    }

    @Test
    void paymentInitiation_needsItsScope_andAnAuthorisedValidConsent() {
        Consent informationOnly = Consent.receive(ConsentId.newId(), ConsentRequest.of(customer(),
                new TppClientId("synthetic-tpp"), Set.of(ConsentScope.ACCOUNT_INFORMATION),
                List.of(firstAccount), VALID_UNTIL), RULES, NOW);
        informationOnly.authorise(NOW);
        Consent consent = authorised();

        assertThatThrownBy(() -> informationOnly.requireAccess(ConsentScope.PAYMENT_INITIATION, NOW))
                .isInstanceOf(ConsentScopeMissingException.class);
        consent.requireAccess(ConsentScope.PAYMENT_INITIATION, VALID_UNTIL.minusSeconds(1));
        assertThatThrownBy(() -> consent.requireAccess(ConsentScope.PAYMENT_INITIATION, VALID_UNTIL))
                .isInstanceOf(ConsentNotValidException.class);
        assertThatThrownBy(() -> received().requireAccess(ConsentScope.PAYMENT_INITIATION, NOW))
                .isInstanceOf(ConsentNotValidException.class);
        consent.revoke(NOW);
        assertThatThrownBy(() -> consent.requireAccess(ConsentScope.PAYMENT_INITIATION, NOW))
                .isInstanceOf(ConsentNotValidException.class);
    }

    @Test
    void consent_coversOnlyItsAccounts() {
        Consent consent = received();

        assertThat(consent.covers(firstAccount)).isTrue();
        assertThat(consent.covers(secondAccount)).isTrue();
        assertThat(consent.covers(new AccountId(UUID.randomUUID()))).isFalse();
    }

    @Test
    void rules_needAWindowShorterThanTheMaximumValidity() {
        assertThatThrownBy(() -> new ConsentRules(Duration.ZERO, MAXIMUM_VALIDITY))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConsentRules(WINDOW, Duration.ofMinutes(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ConsentRules(MAXIMUM_VALIDITY, MAXIMUM_VALIDITY))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private Consent received() {
        return Consent.receive(ConsentId.newId(), request(VALID_UNTIL), RULES, NOW);
    }

    private Consent authorised() {
        Consent consent = received();
        consent.authorise(NOW);
        return consent;
    }

    private ConsentRequest request(Instant validUntil) {
        return ConsentRequest.of(customer(), new TppClientId("synthetic-tpp"),
                Set.of(ConsentScope.PAYMENT_INITIATION, ConsentScope.ACCOUNT_INFORMATION),
                List.of(firstAccount, secondAccount), validUntil);
    }

    private static CustomerId customer() {
        return new CustomerId(UUID.fromString("7f0c6a2e-4b8d-4c1e-9a55-2d3f1e0b9c11"));
    }
}
