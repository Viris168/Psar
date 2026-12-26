package com.psar.ai.service.memory;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.chat.TurnBudget;
import com.psar.common.exception.BadRequestException;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ChatMemory {
    private final JdbcTemplate jdbc;
    private final AiProperties settings;

    private record Pair(String question, String answer) {}

    public record Input(String system, String text, int historyTokens) {}

    public static Input prepare(String text, String locale, int maxTokens) {
        String language = "km".equals(locale) ? "Khmer" : "English";
        String system = """
                You are PSAR's shopping assistant. Reply in %s.
                You have no access to live store data or actions. Say when you cannot verify a fact.
                Do not request credentials, payment details, addresses or private costs.
                """.formatted(language);
        int remaining = maxTokens - TurnBudget.tokens(system) - TurnBudget.tokens(text);
        if (remaining < 0) throw new BadRequestException("Message exceeds the context limit");

        return new Input(system, text, remaining);
    }

    public List<Message> prompt(Turn turn) {
        int remaining = turn.input().historyTokens();
        // A user row alone is not a completed exchange. Filter before LIMIT, newest pairs first.
        var pairs = jdbc.query("""
                select u.content, a.content
                from chat_conversations c
                join chat_messages u on u.conversation_id=c.id and u.role='USER'
                join chat_messages a on a.conversation_id=c.id and a.client_message_id=u.client_message_id
                where c.id=? and c.user_id=? and u.actor_role=? and a.actor_role=u.actor_role
                  and a.role='ASSISTANT' and u.status='COMPLETED' and a.status='COMPLETED'
                  and cast(u.citations as varchar)='[]' and cast(a.citations as varchar)='[]'
                  and u.position < (select position from chat_messages where id=?)
                  and u.client_message_id<>?
                order by u.position desc limit ?
                """, (rs, n) -> new Pair(rs.getString(1), rs.getString(2)),
                turn.conversationId(), turn.actor().userId(), turn.actor().role().name(),
                turn.replyId(), turn.clientMessageId(), settings.memoryTurns());

        var messages = new ArrayDeque<Message>();
        messages.add(new UserMessage(turn.input().text()));
        for (var pair : pairs) {
            remaining -= TurnBudget.tokens(pair.question()) + TurnBudget.tokens(pair.answer());
            if (remaining < 0) break;
            messages.addFirst(new AssistantMessage(pair.answer()));
            messages.addFirst(new UserMessage(pair.question()));
        }
        messages.addFirst(new SystemMessage(turn.input().system()));
        return List.copyOf(messages);
    }
}
