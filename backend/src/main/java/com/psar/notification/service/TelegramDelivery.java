package com.psar.notification.service;

import com.psar.messaging.jobs.QueuedJobs;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.ZoneOffset;

@QueuedJobs
@RequiredArgsConstructor
public class TelegramDelivery implements TelegramSender {
    private final TelegramSettings settings;
    private final TelegramTransport transport;
    private final JdbcTemplate jdbc;
    private final Clock clock;

    /** Commit the claim before I/O. A crash leaves SENDING for reconciliation, never a blind resend. */
    @Override
    @Transactional(propagation = Propagation.NEVER)
    public void send(long id) {
        var rows = jdbc.query("""
                select d.user_id,p.telegram_chat_id,n.message from notification_deliveries d
                join notifications n on n.id=d.notification_id and n.user_id=d.user_id
                join users u on u.id=d.user_id join user_profiles p on p.user_id=u.id
                where d.id=? and d.channel='TELEGRAM' and d.status='PENDING'
                and u.role='ADMIN' and u.is_active and n.type='DAILY_SUMMARY'
                """, (rs, i) -> new Destination(rs.getLong(1), rs.getString(2), rs.getString(3)), id);
        if (rows.isEmpty() || !settings.configured(rows.getFirst().userId())
                || !settings.getVerifiedChats().get(rows.getFirst().userId()).equals(rows.getFirst().chat())) {
            transition(id, "PENDING", "SKIPPED");
            return;
        }
        if (!transition(id, "PENDING", "SENDING")) return;
        var destination = rows.getFirst();
        boolean ok;
        try {
            ok = transport.send(destination.chat(), destination.text());
        } catch (RuntimeException ambiguous) {
            transition(id, "SENDING", "UNKNOWN");
            return;
        }
        transition(id, "SENDING", ok ? "SENT" : "FAILED");
    }

    private boolean transition(long id, String from, String to) {
        return jdbc.update("""
                update notification_deliveries set status=?,updated_at=?,attempts=attempts+?
                where id=? and channel='TELEGRAM' and status=?
                """, to, clock.instant().atOffset(ZoneOffset.UTC), to.equals("SENDING") ? 1 : 0, id, from) == 1;
    }

    private record Destination(long userId, String chat, String text) {}
}
