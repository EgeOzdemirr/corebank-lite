package io.github.egeozdemirr.corebank.notification.domain.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.egeozdemirr.corebank.notification.domain.transfer.Outcome;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import io.github.egeozdemirr.corebank.notification.support.TestEvents;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotificationTemplateTest {

    private static final String MASKED_SOURCE = "TR** **** **** **** **** ** 1111";
    private static final String MASKED_TARGET = "TR** **** **** **** **** ** 2222";

    @Test
    void postedTransfer_notifiesSenderAndBeneficiary_failedOnlyTheSender_reversedBothAgain() {
        assertThat(NotificationTemplate.forOutcome(new Outcome.Posted()))
                .containsExactly(NotificationTemplate.TRANSFER_SENT, NotificationTemplate.TRANSFER_RECEIVED);
        assertThat(NotificationTemplate.forOutcome(new Outcome.Failed("REJECTED_BY_CHECKER")))
                .containsExactly(NotificationTemplate.TRANSFER_FAILED);
        assertThat(NotificationTemplate.forOutcome(new Outcome.Reversed())).containsExactly(
                NotificationTemplate.TRANSFER_REVERSAL_CREDITED, NotificationTemplate.TRANSFER_REVERSAL_DEBITED);
    }

    /** The holders learn that the money moved back, never why (ADR-0016). */
    @Test
    void reversalTexts_tellWhichWayTheMoneyWentBackAndNothingElse() {
        TransferOutcome reversed = TestEvents.reversed();

        assertThat(NotificationTemplate.TRANSFER_REVERSAL_CREDITED.render(reversed)).isEqualTo(MASKED_SOURCE
                + " hesabınızdan " + MASKED_TARGET + " hesabına gönderilen 1500.50 TRY iade edildi ve hesabınıza geri"
                + " yatırıldı. İşlem no: " + reversed.transferId());
        assertThat(NotificationTemplate.TRANSFER_REVERSAL_DEBITED.render(reversed)).isEqualTo(MASKED_TARGET
                + " hesabınıza " + MASKED_SOURCE + " hesabından gelen 1500.50 TRY iade edildi ve hesabınızdan geri"
                + " alındı. İşlem no: " + reversed.transferId());
        assertThat(NotificationTemplate.TRANSFER_REVERSAL_CREDITED.recipientRole().partyOf(reversed))
                .isEqualTo(reversed.source());
        assertThat(NotificationTemplate.TRANSFER_REVERSAL_DEBITED.recipientRole().partyOf(reversed))
                .isEqualTo(reversed.target());
    }

    @Test
    void texts_showMaskedIbansAmountAndTransferIdOnly() {
        TransferOutcome posted = TestEvents.posted();
        TransferOutcome failed = TestEvents.failed();

        assertThat(NotificationTemplate.TRANSFER_SENT.render(posted)).isEqualTo(MASKED_SOURCE + " hesabınızdan "
                + MASKED_TARGET + " hesabına 1500.50 TRY gönderildi. İşlem no: " + posted.transferId());
        assertThat(NotificationTemplate.TRANSFER_RECEIVED.render(posted)).isEqualTo(MASKED_TARGET
                + " hesabınıza 1500.50 TRY geldi. Gönderen hesap: " + MASKED_SOURCE + ". İşlem no: "
                + posted.transferId());
        assertThat(NotificationTemplate.TRANSFER_FAILED.render(failed)).isEqualTo(MASKED_SOURCE + " hesabınızdan "
                + MASKED_TARGET + " hesabına 1500.50 TRY tutarındaki transfer gerçekleşmedi (INSUFFICIENT_FUNDS)."
                + " İşlem no: " + failed.transferId());
    }

    @Test
    void failureText_isOnlyForFailedTransfers() {
        assertThatThrownBy(() -> NotificationTemplate.TRANSFER_FAILED.render(TestEvents.posted()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void recipientRole_picksTheSideOfTheTransfer() {
        TransferOutcome posted = TestEvents.posted();

        assertThat(NotificationTemplate.TRANSFER_SENT.recipientRole().partyOf(posted)).isEqualTo(posted.source());
        assertThat(NotificationTemplate.TRANSFER_RECEIVED.recipientRole().partyOf(posted))
                .isEqualTo(posted.target());
        assertThat(NotificationTemplate.TRANSFER_FAILED.recipientRole()).isEqualTo(RecipientRole.SENDER);
    }

    /** A notification sent again after a failed attempt keeps its id. */
    @Test
    void notificationId_isDerivedFromEventTemplateAndChannel() {
        UUID eventId = UUID.randomUUID();
        NotificationId id = NotificationId.derive(eventId, NotificationTemplate.TRANSFER_SENT, Channel.EMAIL);

        assertThat(NotificationId.derive(eventId, NotificationTemplate.TRANSFER_SENT, Channel.EMAIL)).isEqualTo(id);
        assertThat(NotificationId.derive(eventId, NotificationTemplate.TRANSFER_SENT, Channel.SMS)).isNotEqualTo(id);
        assertThat(NotificationId.derive(eventId, NotificationTemplate.TRANSFER_RECEIVED, Channel.EMAIL))
                .isNotEqualTo(id);
        assertThat(NotificationId.derive(UUID.randomUUID(), NotificationTemplate.TRANSFER_SENT, Channel.EMAIL))
                .isNotEqualTo(id);
        assertThat(id).hasToString(id.value().toString());
    }

    @Test
    void notification_isAddressedToTheRecipientAccountAtMicrosecondPrecision() {
        TransferOutcome posted = TestEvents.posted();
        Instant sentAt = Instant.parse("2026-12-04T10:00:00.123456789Z");

        Notification notification = Notification.of(posted, NotificationTemplate.TRANSFER_RECEIVED, Channel.SMS,
                sentAt);

        assertThat(notification.recipientRole()).isEqualTo(RecipientRole.BENEFICIARY);
        assertThat(notification.recipientAccount()).isEqualTo(posted.target().accountId());
        assertThat(notification.sentAt()).isEqualTo(Instant.parse("2026-12-04T10:00:00.123456Z"));
        assertThat(notification.id()).isEqualTo(NotificationId.derive(posted.eventId(),
                NotificationTemplate.TRANSFER_RECEIVED, Channel.SMS));
    }

    @Test
    void contactAndOutgoingMessage_neverPrintAddressOrText() {
        Contact contact = new Contact("holder@example.invalid", "+999123456789");
        Notification notification = Notification.of(TestEvents.posted(), NotificationTemplate.TRANSFER_SENT,
                Channel.EMAIL, Instant.parse("2026-12-04T10:00:00Z"));
        OutgoingMessage message = new OutgoingMessage(notification, contact.addressFor(Channel.EMAIL), "secret text");

        assertThat(contact.addressFor(Channel.EMAIL)).isEqualTo("holder@example.invalid");
        assertThat(contact.addressFor(Channel.SMS)).isEqualTo("+999123456789");
        assertThat(contact).hasToString("Contact[withheld]");
        assertThat(message.toString()).contains(notification.id().toString(), "TRANSFER_SENT", "EMAIL")
                .doesNotContain("holder@example.invalid", "secret text");
    }
}
