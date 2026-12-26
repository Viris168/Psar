package com.psar.ai.service.memory;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.chat.TurnBudget;
import com.psar.common.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.messages.Message;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor
public class ChatMemory {
    private final JdbcTemplate jdbc;
    private final AiProperties settings;

    private final MemoryManager manager;

    record Pair(String question, String answer) {}

    public record Input(String system, String text, int historyTokens, String language) {}

    private static final String SYSTEM = systemPrompt();

    private static String systemPrompt() {
        try {
            return new org.springframework.core.io.ClassPathResource("ai-knowledge/chat-v1.txt")
                    .getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException missing) {
            throw new IllegalStateException("Missing packaged chat prompt", missing);
        }
    }

    public static Input prepare(String text, String locale, int maxTokens) {
        String system = SYSTEM.formatted("km".equals(locale) ? "Khmer" : "English");
        int remaining = maxTokens - TurnBudget.tokens(system) - TurnBudget.tokens(text);
        if (remaining < 0) throw new BadRequestException("Message exceeds the context limit");

        return new Input(system, text, remaining, locale);
    }

    public List<Message> prompt(Turn turn) {
        return prompt(turn, List.of(), List.of());
    }

    /** Callers must authorize service facts and document excerpts before supplying them. */
    public List<Message> prompt(Turn turn, List<String> serviceFacts, List<String> passages) {
        long revision = manager.revision(turn);
        var pairs = manager.history(turn, revision, settings.memoryTurns(), () -> load(turn));
        var context = manager.context(turn, revision);
        if (manager.revision(turn) != revision) {
            // Consent or history changed during an external read. Discard the stale snapshot.
            return ContextBuilder.build(turn.input(), manager.instructions(turn), "", List.of());
        }
        return ContextBuilder.build(turn.input(), manager.instructions(turn), context, pairs, serviceFacts, passages);
    }

    private List<Pair> load(Turn turn) {
        // A user row alone is not a completed exchange. Filter before LIMIT, newest pairs first.
        return jdbc.query("""
                select u.content, a.content
                from chat_conversations c
                join chat_messages u on u.conversation_id=c.id and u.role='USER'
                join chat_messages a on a.conversation_id=c.id and a.client_message_id=u.client_message_id
                where c.id=? and c.user_id=? and u.position>c.memory_floor and u.actor_role=? and a.actor_role=u.actor_role
                  and a.role='ASSISTANT' and a.tool_name is null and u.status='COMPLETED' and a.status='COMPLETED'
                  and cast(u.citations as varchar)='[]' and cast(a.citations as varchar)='[]'
                  and u.position < (select position from chat_messages where id=?)
                  and u.client_message_id<>?
                order by u.position desc limit ?
                """, (rs, n) -> new Pair(rs.getString(1), rs.getString(2)),
                turn.conversationId(), turn.actor().userId(), turn.actor().role().name(),
                turn.replyId(), turn.clientMessageId(), settings.memoryTurns());

    }
}
