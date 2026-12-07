package io.github.egeozdemirr.corebank.notification.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.egeozdemirr.corebank.notification.application.port.NotificationSender;
import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import io.github.egeozdemirr.corebank.notification.domain.notification.Contact;
import io.github.egeozdemirr.corebank.notification.domain.notification.Notification;
import io.github.egeozdemirr.corebank.notification.domain.notification.NotificationTemplate;
import io.github.egeozdemirr.corebank.notification.domain.notification.OutgoingMessage;
import io.github.egeozdemirr.corebank.notification.domain.notification.RecipientRole;
import io.github.egeozdemirr.corebank.notification.domain.transfer.AccountId;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import io.github.egeozdemirr.corebank.notification.support.TestEvents;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class NotifyTransferOutcomeServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");
    private static final NotificationPolicy DEFAULT_POLICY = new NotificationPolicy(Map.of(
            NotificationTemplate.TRANSFER_SENT, Set.of(Channel.EMAIL, Channel.SMS),
            NotificationTemplate.TRANSFER_RECEIVED, Set.of(Channel.EMAIL),
            NotificationTemplate.TRANSFER_FAILED, Set.of(Channel.EMAIL),
            NotificationTemplate.TRANSFER_REVERSAL_CREDITED, Set.of(Channel.EMAIL),
            NotificationTemplate.TRANSFER_REVERSAL_DEBITED, Set.of(Channel.EMAIL, Channel.SMS)));

    private final Set<UUID> processed = new HashSet<>();
    private final List<Notification> recorded = new ArrayList<>();
    private final List<OutgoingMessage> sent = new ArrayList<>();

    @Test
    void postedTransfer_notifiesTheSenderOnEveryChannelAndTheBeneficiaryByEmail() {
        TransferOutcome posted = TestEvents.posted();

        NotificationOutcome result = service(DEFAULT_POLICY).notifyHolders(posted);

        assertThat(result).isEqualTo(NotificationOutcome.NOTIFIED);
        assertThat(recorded).extracting(Notification::template, Notification::channel, Notification::recipientAccount)
                .containsExactlyInAnyOrder(
                        tuple(NotificationTemplate.TRANSFER_SENT, Channel.EMAIL,
                                posted.source().accountId()),
                        tuple(NotificationTemplate.TRANSFER_SENT, Channel.SMS,
                                posted.source().accountId()),
                        tuple(NotificationTemplate.TRANSFER_RECEIVED, Channel.EMAIL,
                                posted.target().accountId()));
        assertThat(sent).extracting(OutgoingMessage::notification).containsExactlyInAnyOrderElementsOf(recorded);
        assertThat(processed).containsExactly(posted.eventId());
        assertThat(recorded).allSatisfy(notification -> assertThat(notification.sentAt()).isEqualTo(NOW));
    }

    @Test
    void messages_goToTheRecipientsAddressOnTheirChannelWithTheRenderedText() {
        TransferOutcome posted = TestEvents.posted();

        service(DEFAULT_POLICY).notifyHolders(posted);

        assertThat(sent).allSatisfy(message -> {
            Notification notification = message.notification();
            Contact contact = contactOf(notification.recipientAccount());
            assertThat(message.address()).isEqualTo(contact.addressFor(notification.channel()));
            assertThat(message.body()).isEqualTo(notification.template().render(posted));
        });
    }

    @Test
    void reversedTransfer_tellsTheSenderByEmailAndTheBeneficiaryOnEveryChannel() {
        TransferOutcome reversed = TestEvents.reversed();

        NotificationOutcome result = service(DEFAULT_POLICY).notifyHolders(reversed);

        assertThat(result).isEqualTo(NotificationOutcome.NOTIFIED);
        assertThat(recorded).extracting(Notification::template, Notification::channel, Notification::recipientAccount)
                .containsExactlyInAnyOrder(
                        tuple(NotificationTemplate.TRANSFER_REVERSAL_CREDITED, Channel.EMAIL,
                                reversed.source().accountId()),
                        tuple(NotificationTemplate.TRANSFER_REVERSAL_DEBITED, Channel.EMAIL,
                                reversed.target().accountId()),
                        tuple(NotificationTemplate.TRANSFER_REVERSAL_DEBITED, Channel.SMS,
                                reversed.target().accountId()));
        assertThat(sent).allSatisfy(message -> assertThat(message.body())
                .isEqualTo(message.notification().template().render(reversed)));
    }

    @Test
    void failedTransfer_notifiesOnlyTheSender() {
        TransferOutcome failed = TestEvents.failed();

        service(DEFAULT_POLICY).notifyHolders(failed);

        assertThat(recorded).singleElement().satisfies(notification -> {
            assertThat(notification.template()).isEqualTo(NotificationTemplate.TRANSFER_FAILED);
            assertThat(notification.recipientRole()).isEqualTo(RecipientRole.SENDER);
            assertThat(notification.recipientAccount()).isEqualTo(failed.source().accountId());
        });
    }

    /** At-least-once delivery (ADR-0010): the second delivery of an event sends nothing. */
    @Test
    void redeliveredEvent_sendsNothingAgain() {
        TransferOutcome posted = TestEvents.posted();
        NotifyTransferOutcomeService service = service(DEFAULT_POLICY);
        service.notifyHolders(posted);
        int sentBefore = sent.size();

        NotificationOutcome result = service.notifyHolders(posted);

        assertThat(result).isEqualTo(NotificationOutcome.DUPLICATE);
        assertThat(sent).hasSize(sentBefore);
        assertThat(recorded).hasSize(sentBefore);
    }

    @Test
    void templateWithoutChannels_isNotSent() {
        NotificationPolicy emailToSenderOnly = new NotificationPolicy(Map.of(
                NotificationTemplate.TRANSFER_SENT, Set.of(Channel.EMAIL),
                NotificationTemplate.TRANSFER_RECEIVED, Set.of()));

        service(emailToSenderOnly).notifyHolders(TestEvents.posted());

        assertThat(recorded).singleElement().extracting(Notification::template, Notification::channel)
                .containsExactly(NotificationTemplate.TRANSFER_SENT, Channel.EMAIL);
    }

    @Test
    void configuredChannelWithoutSender_failsAtStartup() {
        assertThatThrownBy(() -> NotificationSenders.of(List.of(sender(Channel.EMAIL)), DEFAULT_POLICY))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SMS");
    }

    @Test
    void senders_refuseAChannelTheyDoNotHave() {
        NotificationSenders emailOnly = NotificationSenders.of(List.of(sender(Channel.EMAIL)),
                new NotificationPolicy(Map.of()));

        assertThat(emailOnly.senderFor(Channel.EMAIL).channel()).isEqualTo(Channel.EMAIL);
        assertThatThrownBy(() -> emailOnly.senderFor(Channel.SMS)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void policy_returnsACopyOfTheConfiguredChannels() {
        Set<Channel> channels = DEFAULT_POLICY.channelsFor(NotificationTemplate.TRANSFER_SENT);
        channels.clear();

        assertThat(DEFAULT_POLICY.channelsFor(NotificationTemplate.TRANSFER_SENT))
                .isEqualTo(EnumSet.of(Channel.EMAIL, Channel.SMS));
        assertThat(new NotificationPolicy(Map.of()).channelsFor(NotificationTemplate.TRANSFER_FAILED)).isEmpty();
    }

    /** A failed send fails the whole event, so the transaction rolls back and the event is retried. */
    @Test
    void failingSender_failsTheEvent() {
        NotificationSender failingSms = new NotificationSender() {
            @Override
            public Channel channel() {
                return Channel.SMS;
            }

            @Override
            public void send(OutgoingMessage message) {
                throw new IllegalStateException("gateway unavailable");
            }
        };
        NotifyTransferOutcomeService service = new NotifyTransferOutcomeService(this::markProcessed,
                NotifyTransferOutcomeServiceTest::contactOf, recorded::add,
                NotificationSenders.of(List.of(sender(Channel.EMAIL), failingSms), DEFAULT_POLICY), DEFAULT_POLICY,
                Clock.fixed(NOW, ZoneOffset.UTC));

        assertThatThrownBy(() -> service.notifyHolders(TestEvents.posted()))
                .isInstanceOf(IllegalStateException.class);
    }

    private NotifyTransferOutcomeService service(NotificationPolicy policy) {
        NotificationSenders senders = NotificationSenders.of(List.of(sender(Channel.EMAIL), sender(Channel.SMS)),
                policy);
        return new NotifyTransferOutcomeService(this::markProcessed, NotifyTransferOutcomeServiceTest::contactOf,
                recorded::add, senders, policy, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private boolean markProcessed(UUID eventId, Instant processedAt) {
        return processed.add(eventId);
    }

    private static Contact contactOf(AccountId accountId) {
        return new Contact(accountId + "@example.invalid", "+999" + Math.abs(accountId.hashCode()));
    }

    private NotificationSender sender(Channel channel) {
        return new NotificationSender() {
            @Override
            public Channel channel() {
                return channel;
            }

            @Override
            public void send(OutgoingMessage message) {
                sent.add(message);
            }
        };
    }
}
