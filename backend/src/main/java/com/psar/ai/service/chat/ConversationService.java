package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.dto.response.ChatMessage;
import com.psar.ai.dto.response.Conversation;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.BadRequestException;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ForbiddenException;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ConversationService {
    // Reject obvious credentials and payment details before either persistence or provider access.
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?i)\\b(?:password|api[_ -]?key|access[_ -]?token|unit[_ -]?cost|address)\\s*[:=]"
            + "|\\bbearer\\s+\\S+|(?<!\\d)(?:\\d[ -]?){13,19}(?!\\d)");

    private final JdbcTemplate jdbc;
    private final Actor.Resolver actors;
    private final AiProperties settings;

    public record Turn(Actor actor, UUID conversationId, UUID clientMessageId,
                       UUID replyId, ChatMemory.Input input) {}

    @Transactional
    public Conversation create(long userId) {
        actors.requireActive(userId);
        var id = UUID.randomUUID();
        jdbc.update("insert into chat_conversations(id,user_id) values (?,?)", id, userId);
        return new Conversation(id, "");
    }

    private Pageable page(Pageable page) {
        return PageRequest.of(page.getPageNumber(), Math.min(100, page.getPageSize()));
    }

    @Transactional(readOnly = true)
    public PageResponse<Conversation> list(long userId, Pageable requested) {
        Actor actor = actors.requireActive(userId);
        var page = page(requested);
        long count = jdbc.queryForObject("select count(*) from chat_conversations where user_id=?", Long.class, userId);
        var rows = jdbc.query("""
                select c.id, case when exists (
                    select 1 from chat_messages m where m.conversation_id=c.id and m.actor_role<>?
                ) then '' else c.title end as title
                from chat_conversations c where c.user_id=?
                order by c.updated_at desc, c.id desc limit ? offset ?
                """, (rs, n) -> new Conversation(rs.getObject("id", UUID.class), rs.getString("title")),
                actor.role().name(), userId, page.getPageSize(), page.getOffset());
        return PageResponse.from(new PageImpl<>(rows, page, count));
    }

    private Actor owner(long userId, UUID id, boolean lock) {
        Actor actor = actors.requireActive(userId);
        try {
            if (jdbc.queryForList("select id from chat_conversations where id=? and user_id=?"
                    + (lock ? " for update nowait" : ""), UUID.class, id, userId).isEmpty()) {
                throw NotFoundException.of("Conversation");
            }
        } catch (PessimisticLockingFailureException busy) {
            throw new ConflictException("Conversation is busy");
        }
        return actor;
    }

    // Never expose tool rows or partial output. Sourced replies require M3 visibility checks.
    private static final String VISIBLE = """
             from chat_messages where conversation_id=? and actor_role=? and role in ('USER','ASSISTANT')
             and cast(citations as varchar)='[]'
            """;

    @Transactional(readOnly = true)
    public PageResponse<ChatMessage> history(long userId, UUID id, Pageable requested) {
        var role = owner(userId, id, false).role().name();
        var page = page(requested);
        long count = jdbc.queryForObject("select count(*)" + VISIBLE, Long.class, id, role);
        var rows = jdbc.query("select id,client_message_id,position,role,language,status,content" + VISIBLE
                + " order by position limit ? offset ?", (rs, n) -> new ChatMessage(
                rs.getObject("id", UUID.class), rs.getObject("client_message_id", UUID.class),
                rs.getLong("position"), rs.getString("role"), rs.getString("language"),
                rs.getString("status"), "COMPLETED".equals(rs.getString("status")) ? rs.getString("content") : "",
                List.of(), null), id, role, page.getPageSize(), page.getOffset());
        return PageResponse.from(new PageImpl<>(rows, page, count));
    }

    @Transactional
    public Turn reserve(long userId, UUID id, SendMessage request, TurnBudget budget) {
        String text = Normalizer.normalize(request.text().strip(), Normalizer.Form.NFC);
        if (text.isBlank() || text.indexOf(0) >= 0 || text.codePointCount(0, text.length()) > settings.maxInputChars()) {
            throw new BadRequestException("Invalid message length or content");
        }
        if (SENSITIVE.matcher(text).find()) {
            throw new BadRequestException("Remove sensitive information before sending");
        }
        var input = ChatMemory.prepare(text, request.language(), settings.maxContextTokens());
        budget.remaining();
        var actor = owner(userId, id, true);
        budget.remaining();
        var clientId = request.clientMessageId();
        if (jdbc.queryForObject("""
                select exists(select 1 from chat_messages
                    where conversation_id=? and (client_message_id=? or status='STREAMING'))
                """, Boolean.class, id, clientId)) {
            throw new ConflictException("Turn already exists or conversation is busy");
        }
        String insert = """
                insert into chat_messages(id,conversation_id,client_message_id,role,actor_role,language,status,content)
                values (?,?,?,?,?,?,?,?)
                """;
        var replyId = UUID.randomUUID();
        jdbc.update(insert, UUID.randomUUID(), id, clientId, "USER", actor.role().name(), request.language(), "COMPLETED", text);
        jdbc.update(insert, replyId, id, clientId, "ASSISTANT", actor.role().name(), request.language(), "STREAMING", "");
        touch(id);
        budget.remaining();
        return new Turn(actor, id, clientId, replyId, input);
    }

    public void checkAccess(Turn turn) {
        if (!actors.requireActive(turn.actor().userId()).equals(turn.actor())) {
            throw new ForbiddenException("Conversation access changed");
        }
    }

    @Transactional
    public boolean complete(Turn turn, String text, TurnBudget budget) {
        checkAccess(turn);
        if (jdbc.update("""
                update chat_messages set status='COMPLETED', content=? where id=? and status='STREAMING'
                """, text, turn.replyId()) == 0) return false;
        touch(turn.conversationId());
        budget.remaining();
        return true;
    }

    public void stop(Turn turn, boolean failed) {
        jdbc.update("update chat_messages set status=? where id=? and status='STREAMING'",
                failed ? "FAILED" : "INTERRUPTED", turn.replyId());
    }

    private void touch(UUID id) {
        jdbc.update("update chat_conversations set updated_at=current_timestamp where id=?", id);
    }
}
