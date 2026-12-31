package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import com.psar.ai.config.AiRollout;
import com.psar.ai.service.rag.PolicyAnswers;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.dto.response.ChatMessage;
import com.psar.ai.dto.response.Conversation;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.memory.MemoryManager;
import com.psar.ai.service.memory.MemoryPolicyService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.StoreTools;
import com.psar.ai.service.action.PurchaseActions;
import com.psar.ai.service.action.Proposals;
import com.psar.common.exception.BadRequestException;
import com.psar.common.exception.ConflictException;
import com.psar.common.exception.ForbiddenException;
import com.psar.common.exception.NotFoundException;
import com.psar.common.web.PageResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.QueryTimeoutException;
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
    private final PurchaseActions actions;
    private final ObjectProvider<PolicyAnswers> rag;
    private final Actor.Resolver actors;
    private final AiRollout rollout;
    private final AiProperties settings;

    private final TurnRecoveryService recovery;
    private final ApplicationEventPublisher events;
    private final ObjectProvider<MemoryPolicyService> policies;

    public sealed interface Reservation permits Turn, Replay {}
    public record Replay(Actor actor, UUID clientMessageId, String text, List<Citation> citations, Proposals.Summary proposal) implements Reservation {}
    public record Turn(Actor actor, UUID conversationId, UUID clientMessageId,
                       UUID replyId, long attempt, ChatMemory.Input input) implements Reservation {}

    private record Existing(UUID id, String text, String language, String role, String status,
                            String answer, long attempt, boolean visible, String sources) {}

    @Transactional
    public Conversation create(long userId) {
        rollout.requireChat(actors.requireActive(userId));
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
        } catch (PessimisticLockingFailureException | QueryTimeoutException busy) {
            if (!lock) throw busy;
            throw new ConflictException("Conversation is busy");
        }
        return actor;
    }

    // Never expose tool rows or partial output. Sourced replies require M3 visibility checks.
    private static final String VISIBLE = """
             from chat_messages where conversation_id=? and actor_role=? and role in ('USER','ASSISTANT')
            """;

    @Transactional(readOnly = true)
    public PageResponse<ChatMessage> history(long userId, UUID id, Pageable requested) {
        var actor = owner(userId, id, false);
        var role = actor.role().name();
        var page = page(requested);
        long count = jdbc.queryForObject("select count(*)" + VISIBLE, Long.class, id, role);
        var rows = jdbc.query("select id,client_message_id,position,role,language,status,content,tool_name,cast(citations as varchar) as sources" + VISIBLE
                + " order by position limit ? offset ?", (rs, n) -> {
            String json = rs.getString("sources");
            List<Citation> refs = List.of();
            boolean visible = "COMPLETED".equals(rs.getString("status"));
            if (!"[]".equals(json)) {
                var service = rag.getIfAvailable();
                if (service != null) refs = service.decode(json);
                visible = visible && !refs.isEmpty() && service != null && service.visible(actor,refs);
            }
            return new ChatMessage(
                rs.getObject("id", UUID.class), rs.getObject("client_message_id", UUID.class),
                rs.getLong("position"), rs.getString("role"), rs.getString("language"),
                rs.getString("status"), visible ? rs.getString("content") : "",
                visible ? refs : List.of(), "PURCHASE_PROPOSAL".equals(rs.getString("tool_name"))
                        ? actions.lookup(new Actor.Turn(userId,id,rs.getObject(2,UUID.class))) : null);
        }, id, role, page.getPageSize(), page.getOffset());
        return PageResponse.from(new PageImpl<>(rows, page, count));
    }

    @Transactional
    public Reservation reserve(long userId, UUID id, SendMessage request, TurnBudget budget) {
        String text = Normalizer.normalize(request.text().strip(), Normalizer.Form.NFC);
        var actor = owner(userId, id, true);
        rollout.requireChat(actor);
        budget.remaining();
        var clientId = request.clientMessageId();
        var requestTool = StoreTools.parse(text);
        if (requestTool != null) {
            requestTool.authorize(actor);
            if (requestTool.capability() == Actor.Capability.PURCHASE_PROPOSAL) rollout.requireProposals();
        }
        recovery.recoverConversation(id);
        var existing = jdbc.query("""
                select a.id, u.content, u.language, u.actor_role, a.status, a.content, a.attempt,
                       a.actor_role=u.actor_role, cast(a.citations as varchar)
                from chat_messages u join chat_messages a
                  on a.conversation_id=u.conversation_id and a.client_message_id=u.client_message_id
                where u.conversation_id=? and u.client_message_id=? and u.role='USER' and a.role='ASSISTANT'
                """, (rs, n) -> new Existing(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                rs.getString(4), rs.getString(5), rs.getString(6), rs.getLong(7), rs.getBoolean(8),rs.getString(9)),
                id, clientId).stream().findFirst().orElse(null);

        if (existing != null) {
            if (!existing.visible() || !actor.role().name().equals(existing.role())) {
                throw NotFoundException.of("Message");
            }
            if (!text.equals(existing.text()) || !request.language().equals(existing.language())) {
                throw new ConflictException("Message ID already used with different input");
            }
            if ("COMPLETED".equals(existing.status())) {
                List<Citation> refs = List.of();
                if (!"[]".equals(existing.sources())) {
                    var service = rag.getIfAvailable();
                    if (service == null) throw NotFoundException.of("Message");
                    refs = service.decode(existing.sources());
                    if (refs.isEmpty()) throw NotFoundException.of("Message");
                    service.check(actor,refs);
                }
                return new Replay(actor, clientId, existing.answer(),refs,requestTool != null && requestTool.draft()!=null
                        ? actions.lookup(new Actor.Turn(userId,id,clientId)) : null);
            }
        }
        if (jdbc.queryForObject("""
                select exists(select 1 from chat_messages where conversation_id=? and status='STREAMING')
                """, Boolean.class, id)) {
            throw new ConflictException("Conversation has an active turn");
        }
        if (text.isBlank() || text.indexOf(0) >= 0 || text.codePointCount(0, text.length()) > settings.maxInputChars()) {
            throw new BadRequestException("Invalid message length or content");
        }
        // Only validated UUID/quantity commands can be mistaken for card numbers.
        boolean idsOnly = requestTool != null && (requestTool.draft()!=null
                || requestTool.capability()==Actor.Capability.OWN_ORDERS);
        String screened = OrderQuestion.parse(text,request.language()) == null
                ? text : OrderQuestion.ID.matcher(text).replaceAll(" ");
        if ((!idsOnly && SENSITIVE.matcher(screened).find()) || text.matches("(?is).*\\bunit[ _-]?costs?\\b.*")) {
            throw new BadRequestException("Remove sensitive information before sending");
        }
        var input = ChatMemory.prepare(text, request.language(), settings.maxContextTokens());
        budget.remaining();
        if (existing != null) {
            int claimed = jdbc.update("""
                    update chat_messages set status='STREAMING', content='', attempt=attempt+1,
                        attempt_started_at=current_timestamp
                    where id=? and attempt=? and status in ('FAILED','INTERRUPTED')
                    """, existing.id(), existing.attempt());
            if (claimed != 1) throw new ConflictException("Turn already claimed");
            touch(id);
            budget.remaining();
            return new Turn(actor, id, clientId, existing.id(), existing.attempt() + 1, input);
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
        return new Turn(actor, id, clientId, replyId, 1, input);
    }

    // Resolve a pronoun only against the immediately preceding completed, owned order turn.
    public UUID previousOrder(Turn turn) {
        checkAccess(turn.actor());
        var previous = jdbc.queryForList("""
                select u.content from chat_messages u join chat_messages a
                  on u.conversation_id=a.conversation_id and u.client_message_id=a.client_message_id
                join chat_conversations c on c.id=a.conversation_id
                where c.id=? and c.user_id=? and u.actor_role=? and a.actor_role=u.actor_role
                  and u.role='USER' and a.role='ASSISTANT' and u.status='COMPLETED'
                  and a.status='COMPLETED' and a.tool_name in ('OWN_ORDERS','POLICY')
                  and a.position=(select max(position) from chat_messages where conversation_id=c.id
                    and role='ASSISTANT' and status='COMPLETED')
                """,String.class,turn.conversationId(),turn.actor().userId(),turn.actor().role().name());
        if (previous.size()!=1) return null;
        String text=previous.getFirst();
        var direct=StoreTools.parse(text);
        if (direct!=null && direct.capability()==Actor.Capability.OWN_ORDERS && !direct.argument().isBlank())
            return UUID.fromString(direct.argument());
        var mixed=OrderQuestion.parse(text,turn.input().language());
        return mixed==null ? null : mixed.order();
    }

    public void checkAccess(Actor actor) {
        if (!actors.requireActive(actor.userId()).equals(actor)) {
            throw new ForbiddenException("Conversation access changed");
        }
    }

    @Transactional
    public boolean complete(Turn turn, String text, TurnBudget budget) {
        return complete(turn,text,budget,null);
    }

    @Transactional
    public boolean complete(Turn turn, String text, TurnBudget budget, PolicyAnswers.Answer policy) {
        checkAccess(turn.actor());
        var tool = StoreTools.parse(turn.input().text());
        if (policy != null) {
            if (tool != null || !text.equals(policy.text())) throw new IllegalArgumentException("Invalid policy turn");
            if (!policy.citations().isEmpty()) rag.getObject().check(turn.actor(),policy.citations());
            if (jdbc.update("""
                    update chat_messages set status='COMPLETED', content=?,tool_name='POLICY',citations=cast(? as jsonb)
                    where id=? and attempt=? and status='STREAMING'
                    """,text,policy.citations().isEmpty() ? "[]" : rag.getObject().encode(policy.citations()),turn.replyId(),turn.attempt())==0) return false;
        } else if (jdbc.update("""
                update chat_messages set status='COMPLETED', content=?, tool_name=? where id=? and attempt=? and status='STREAMING'
                """, text, tool == null ? null : tool.capability().name(), turn.replyId(), turn.attempt()) == 0) return false;
        if (tool != null && tool.draft()!=null) {
            actions.propose(new Actor.Turn(turn.actor().userId(),turn.conversationId(),turn.clientMessageId()),tool.draft());
        }
        if (tool == null && policy == null) policies.ifAvailable(memory -> memory.recordCompletedTurn(turn));
        jdbc.update("update chat_conversations set updated_at=current_timestamp, memory_revision=memory_revision+1 where id=?",
                turn.conversationId());
        long revision = jdbc.queryForObject("select memory_revision from chat_conversations where id=?",
                Long.class, turn.conversationId());
        events.publishEvent(new MemoryManager.Committed(turn, text, revision, settings.memoryTurns(), tool != null || policy != null));
        budget.remaining();
        return true;
    }

    public void stop(Turn turn, boolean failed) {
        jdbc.update("update chat_messages set status=? where id=? and attempt=? and status='STREAMING'",
                failed ? "FAILED" : "INTERRUPTED", turn.replyId(), turn.attempt());
    }

    private void touch(UUID id) {
        jdbc.update("update chat_conversations set updated_at=current_timestamp where id=?", id);
    }
}
