package io.github.egeozdemirr.corebank.notification.infrastructure.persistence;

import io.github.egeozdemirr.corebank.notification.application.port.NotificationLog;
import io.github.egeozdemirr.corebank.notification.domain.notification.Notification;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Identifiers only: the table has no column for an address or a text. */
@Repository
class JdbcNotificationLog implements NotificationLog {

    private static final String INSERT = """
            INSERT INTO notification (id, event_id, transfer_id, template, channel, recipient_role,
                                      recipient_account_id, sent_at)
            VALUES (:id, :eventId, :transferId, :template, :channel, :recipientRole, :recipientAccountId, :sentAt)
            """;

    private final JdbcClient jdbcClient;

    JdbcNotificationLog(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Override
    public void record(Notification notification) {
        jdbcClient.sql(INSERT)
                .param("id", notification.id().value())
                .param("eventId", notification.eventId())
                .param("transferId", notification.transferId().value())
                .param("template", notification.template().name())
                .param("channel", notification.channel().name())
                .param("recipientRole", notification.recipientRole().name())
                .param("recipientAccountId", notification.recipientAccount().value())
                .param("sentAt", OffsetDateTime.ofInstant(notification.sentAt(), ZoneOffset.UTC))
                .update();
    }
}
