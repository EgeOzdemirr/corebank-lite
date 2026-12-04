package io.github.egeozdemirr.corebank.notification.infrastructure.sender;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.egeozdemirr.corebank.notification.domain.notification.Channel;
import io.github.egeozdemirr.corebank.notification.domain.notification.Notification;
import io.github.egeozdemirr.corebank.notification.domain.notification.NotificationTemplate;
import io.github.egeozdemirr.corebank.notification.domain.notification.OutgoingMessage;
import io.github.egeozdemirr.corebank.notification.domain.transfer.TransferOutcome;
import io.github.egeozdemirr.corebank.notification.support.TestEvents;
import java.time.Instant;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** A simulated delivery logs identifiers only: never the address, the text or anything in it (KVKK). */
@ExtendWith(OutputCaptureExtension.class)
class SimulatedSendersTest {

    private static final String ADDRESS = "holder@example.invalid";

    @Test
    void email_logsIdentifiersOnly(CapturedOutput output) {
        assertLoggedWithoutContent(new SimulatedEmailSender().channel(), output, new SimulatedEmailSender()::send);
    }

    @Test
    void sms_logsIdentifiersOnly(CapturedOutput output) {
        assertLoggedWithoutContent(new SimulatedSmsSender().channel(), output, new SimulatedSmsSender()::send);
    }

    @Test
    void sendersServeTheirChannel() {
        assertThat(new SimulatedEmailSender().channel()).isEqualTo(Channel.EMAIL);
        assertThat(new SimulatedSmsSender().channel()).isEqualTo(Channel.SMS);
    }

    private static void assertLoggedWithoutContent(Channel channel, CapturedOutput output,
                                                   Consumer<OutgoingMessage> sender) {
        TransferOutcome posted = TestEvents.posted();
        Notification notification = Notification.of(posted, NotificationTemplate.TRANSFER_SENT, channel,
                Instant.parse("2026-12-04T10:00:00Z"));
        String body = NotificationTemplate.TRANSFER_SENT.render(posted) + " " + TestEvents.BENEFICIARY_NAME;

        sender.accept(new OutgoingMessage(notification, ADDRESS, body));

        assertThat(output.getOut()).contains("Notification sent (simulated)", "notificationId=" + notification.id(),
                "template=TRANSFER_SENT", "channel=" + channel, "transferId=" + posted.transferId());
        assertThat(output.getOut()).doesNotContain(ADDRESS, body, "TR**", TestEvents.BENEFICIARY_NAME);
    }
}
