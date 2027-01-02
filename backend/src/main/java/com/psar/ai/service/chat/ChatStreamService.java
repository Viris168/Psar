package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.cost.CostLedger;
import com.psar.ai.service.rag.PolicyAnswers;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.chat.ConversationService.Replay;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.StoreTools;
import com.psar.ai.service.action.PurchaseActions;
import com.psar.common.exception.ApiException;
import com.psar.common.exception.ErrorCode;
import com.psar.common.exception.NotFoundException;
import com.psar.common.handler.ErrorResponse;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Service
public class ChatStreamService {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(ChatStreamService.class);
    private final CostLedger costs;
    private final ConversationService conversations;
    private final ChatMemory memory;
    private final AiProperties settings;
    private final ObjectProvider<ChatProvider> providers;
    private final ChatLimits limits;
    private final StoreTools tools;
    private final PurchaseActions actions;
    private final ObjectProvider<PolicyAnswers> rag;
    private final ConcurrentHashMap<Actor.Turn, Session> active = new ConcurrentHashMap<>();

    public ChatStreamService(ConversationService conversations, ChatMemory memory, AiProperties settings,
                             ObjectProvider<ChatProvider> providers, StoreTools tools, PurchaseActions actions,
                             ObjectProvider<PolicyAnswers> rag, CostLedger costs) {
        this.costs = costs;
        this.rag = rag;
        this.tools = tools;
        this.actions = actions;
        this.conversations = conversations;
        this.memory = memory;
        this.settings = settings;
        this.providers = providers;
        this.limits = new ChatLimits(settings, System::nanoTime);
    }

    public void cancel(long userId, UUID conversationId, UUID clientMessageId) {
        var session = active.get(new Actor.Turn(userId, conversationId, clientMessageId));
        if (session == null) throw NotFoundException.of("Active turn");
        session.stop(null);
    }

    public SseEmitter stream(long userId, UUID conversationId, SendMessage request) {
        var budget = new TurnBudget(settings.timeout(), System::nanoTime);
        var provider = settings.enabled() ? providers.getIfAvailable() : null;
        if (provider == null) throw new Unavailable();
        var permit = limits.acquire(userId);
        Turn turn = null;
        try {
            budget.remaining();
            var reservation = conversations.reserve(userId, conversationId, request, budget);
            if (reservation instanceof Replay replay) {
                var result = replay(replay, budget);
                permit.close();
                return result;
            }
            turn = (Turn) reservation;
            var session = new Session(turn, budget, permit);
            session.start(provider);
            return session.emitter;
        } catch (RuntimeException ex) {
            permit.close();
            if (turn != null) conversations.stop(turn, true);
            throw ex;
        }
    }

    // Replay committed text without registering a worker, calling tools or writing new rows.
    private SseEmitter replay(Replay saved, TurnBudget budget) {
        conversations.checkAccess(saved.actor());
        var emitter = new SseEmitter(Math.max(1, TimeUnit.NANOSECONDS.toMillis(budget.remaining())));
        send(emitter, new ChatEvent.Start(saved.clientMessageId(), 1));
        if (!saved.citations().isEmpty()) rag.getObject().check(saved.actor(),saved.citations());
        send(emitter, new ChatEvent.Delta(saved.clientMessageId(), 2, saved.text()));
        int seq=2;
        for (var c:saved.citations()) send(emitter,new ChatEvent.Citation(saved.clientMessageId(),++seq,c));
        if (saved.proposal()!=null) send(emitter,new ChatEvent.Proposal(saved.clientMessageId(),++seq,saved.proposal()));
        send(emitter, new ChatEvent.Done(saved.clientMessageId(), ++seq));
        emitter.complete();
        return emitter;
    }

    private static void send(SseEmitter emitter, ChatEvent event) {
        try {
            emitter.send(SseEmitter.event().name(event.eventName()).data(event, MediaType.APPLICATION_JSON));
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private class Session {
        private final Turn turn;
        private final TurnBudget budget;
        private final ChatLimits.Permit permit;
        private final Actor.Turn key;
        private final SseEmitter emitter;
        private final StringBuilder reply = new StringBuilder();
        private final Thread alarm = Thread.ofVirtual().unstarted(this::watchDeadline);
        private Thread worker;
        private volatile boolean terminal;
        // The deadline thread can race a provider callback. Serialize sequence numbers with event writes.
        private final Object output = new Object();
        private int seq = 1;
        private volatile int maxReplyTokens = settings.maxOutputTokens();
        private PolicyAnswers.Answer policy;

        Session(Turn turn, TurnBudget budget, ChatLimits.Permit permit) {
            this.turn = turn;
            this.budget = budget;
            this.permit = permit;
            key = new Actor.Turn(turn.actor().userId(), turn.conversationId(), turn.clientMessageId());
            emitter = new SseEmitter(Math.max(1, TimeUnit.NANOSECONDS.toMillis(budget.remaining())));
        }

        void start(ChatProvider provider) {
            // Queue start so MVC commits the SSE headers before concurrent writes.
            send(emitter, new ChatEvent.Start(turn.clientMessageId(), 1));
            worker = Thread.ofVirtual().unstarted(() -> run(provider));
            emitter.onTimeout(() -> stop(ErrorCode.AI_TIMEOUT));
            emitter.onError(error -> stop(null));
            emitter.onCompletion(() -> stop(null));
            active.put(key, this);
            alarm.start();
            worker.start();
        }

        private void watchDeadline() {
            try {
                TimeUnit.NANOSECONDS.sleep(budget.remaining());
            } catch (InterruptedException finished) {
                return;
            } catch (TurnBudget.Timeout expired) {
                // Reservation and setup consumed the allowance.
            }
            stop(ErrorCode.AI_TIMEOUT);
        }

        private PolicyAnswers.Answer mixed(OrderQuestion request, PolicyAnswers service, ChatProvider provider) {
            boolean km = turn.input().language().equals("km");
            String fact = km ? "សូមបញ្ជាក់លេខសម្គាល់ការបញ្ជាទិញ។" : "Please specify one order ID to check its status.";
            String compactFact = null;
            String topic=request.topic();
            UUID id = request.followUp() ? conversations.previousOrder(turn) : request.order();
            if (id != null) {
                new TurnBudget.Tools(settings).claim(1);
                try {
                    var owned=tools.ownedOrder(turn.actor(),id);
                    fact=owned.summary(km);
                    compactFact=owned.conciseSummary(km);
                    if (owned.publicProduct().isPresent()) topic+=" "+owned.publicProduct().get();
                } catch (com.psar.common.exception.ForbiddenException denied) {
                    throw denied;
                } catch (RuntimeException unavailable) {
                    fact = km ? "មិនអាចផ្ទៀងផ្ទាត់ការបញ្ជាទិញបានទេ។" : "I could not verify that order.";
                }
            }
            if (compactFact == null) compactFact = fact;
            conversations.checkAccess(turn.actor());
            budget.remaining();
            var answer = new PolicyAnswers.Answer(km ? "មិនអាចផ្ទៀងផ្ទាត់គោលការណ៍បានទេ។"
                    : "I could not verify the policy.",java.util.List.of());
            if (service != null) {
                try {
                    var retrieved = service.answer(turn,topic,provider);
                    if (TurnBudget.tokens(fact + "\n\n" + retrieved.text()) > settings.maxOutputTokens())
                        fact = compactFact;
                    if (TurnBudget.tokens(fact + "\n\n" + retrieved.text()) <= settings.maxOutputTokens())
                        answer = retrieved;
                } catch (ApiException denied) {
                    throw denied;
                } catch (RuntimeException unavailable) {
                    // Preserve the verified order fact. Never fall through to an ungrounded model.
                    budget.remaining();
                }
            }
            if (TurnBudget.tokens(fact + "\n\n" + answer.text()) > settings.maxOutputTokens())
                fact = compactFact;
            return new PolicyAnswers.Answer(fact + "\n\n" + answer.text(),answer.citations());
        }

        private void checkRetry() {
            budget.remaining();
            if (terminal) throw new IllegalStateException("Stream closed");
            conversations.checkAccess(turn.actor());
        }

        private void run(ChatProvider provider) {
            var meter = costs.turn(key);
            boolean success = false;
            try {
                if (terminal) return;
                budget.remaining();
                String social = LocalReplies.answer(turn.input().text(), turn.input().language());
                String local = costs.localRepliesEnabled() ? social : null;
                var tool = local == null ? StoreTools.parse(turn.input().text()) : null;
                var service = local == null && tool == null ? rag.getIfAvailable() : null;
                var order = local == null && tool == null && turn.actor().role()==Actor.Role.CUSTOMER
                        ? OrderQuestion.parse(turn.input().text(),turn.input().language()) : null;
                String query = service == null || order != null ? null : service.query(turn);
                var discovered = service != null && order == null && query == null && social == null
                        ? service.discover(turn) : null;
                if (discovered != null) query = discovered.query();
                if (local != null) {
                    conversations.checkAccess(turn.actor());
                    delta(local);
                } else if (order != null) {
                    policy = mixed(order,service,meter.selector(provider, this::checkRetry));
                    if (!policy.citations().isEmpty()) service.check(turn.actor(),policy.citations());
                    delta(policy.text());
                } else if (tool == null && service == null && PolicyAnswers.isPolicyQuestion(turn.input().text())) {
                    // Disabling retrieval must not route policy questions to ungrounded chat.
                    conversations.checkAccess(turn.actor());
                    policy = PolicyAnswers.unsupported(turn);
                    delta(policy.text());
                } else if (query != null) {
                    conversations.checkAccess(turn.actor());
                    var selector = meter.selector(provider, this::checkRetry);
                    policy = discovered == null ? service.answer(turn,query,selector)
                            : service.answerDiscovered(turn,discovered,selector);
                    service.check(turn.actor(),policy.citations());
                    delta(policy.text());
                } else if (tool != null) {
                    conversations.checkAccess(turn.actor());
                    budget.remaining();
                    if (terminal) return;
                    new TurnBudget.Tools(settings).claim(1);
                    delta(tools.answer(turn.actor(),tool,turn.input().language()));
                } else {
                    var messages = memory.prompt(turn);
                    conversations.checkAccess(turn.actor());
                    budget.remaining();
                    if (terminal) return;
                    var kind = OutputBudget.classify(turn.input().text());
                    maxReplyTokens = costs.outputTokens(kind);
                    var metered = meter.wrap(provider, kind);
                    if (kind == OutputBudget.Kind.COMPARISON)
                        messages = OutputBudget.conciseComparison(messages, settings.maxContextTokens(), turn.input().language());
                    else if (costs.adaptiveOutputEnabled() && kind == OutputBudget.Kind.SIMPLE)
                        messages = OutputBudget.conciseDefinition(messages, settings.maxContextTokens(), turn.input().language());
                    // Sentence safety applies independently of adaptive pricing and routing.
                    var bounded = new BoundedReply(maxReplyTokens, this::delta);
                    metered.stream(messages, bounded);
                    bounded.complete();
                }
                if (reply.isEmpty() || reply.toString().isBlank()) throw new Unavailable();
                if (finish()) {
                    try {
                        if (policy != null && !policy.citations().isEmpty()) {
                            service.check(turn.actor(),policy.citations());
                            for (var ref:policy.citations())
                                send(emitter,new ChatEvent.Citation(turn.clientMessageId(),++seq,ref));
                        }
                        if (tool != null && tool.draft()!=null) {
                            var proposal = actions.lookup(key);
                            send(emitter,new ChatEvent.Proposal(turn.clientMessageId(),++seq,proposal));
                        }
                        send(emitter, new ChatEvent.Done(turn.clientMessageId(), ++seq));
                        success = true;
                    } catch (ApiException revoked) {
                        send(emitter, new ChatEvent.Error(turn.clientMessageId(), ++seq,
                                ErrorResponse.of(revoked.getErrorCode(), "Source unavailable")));
                    } finally {
                        emitter.complete();
                    }
                }
            } catch (UncheckedIOException disconnected) {
                stop(null);
            } catch (TurnBudget.Timeout timeout) {
                stop(ErrorCode.AI_TIMEOUT);
            } catch (OutputBudget.Incomplete incomplete) {
                stop(ErrorCode.AI_OUTPUT_INCOMPLETE);
            } catch (ChatLimits.Limited limit) {
                stop(ErrorCode.AI_RATE_LIMITED);
            } catch (ApiException rejected) {
                stop(rejected.getErrorCode());
            } catch (RuntimeException failure) {
                stop(ErrorCode.AI_UNAVAILABLE);
            } finally {
                LOG.debug("AI turn request={} usage={} completed={}", key.clientMessageId(), meter.id(), success);
                meter.finish(success);
                // Keep the permit until the provider actually exits, even if it ignores cancellation.
                permit.close();
                active.remove(key, this);
                alarm.interrupt();
            }
        }

        private void delta(String text) {
            if (terminal) throw new IllegalStateException("Stream closed");
            budget.remaining();
            conversations.checkAccess(turn.actor());
            if (text.isEmpty()) return;
            if (TurnBudget.tokens(reply.toString() + text) > maxReplyTokens) {
                throw new ChatLimits.Limited();
            }
            synchronized (output) {
                budget.remaining();
                if (terminal) throw new IllegalStateException("Stream closed");
                reply.append(text);
                send(emitter, new ChatEvent.Delta(turn.clientMessageId(), ++seq, text));
            }
        }

        private synchronized boolean finish() {
            if (terminal) return false;
            budget.remaining();
            if (!conversations.complete(turn, reply.toString(), budget, policy)) throw new Unavailable();
            terminal = true;
            return true;
        }

        // Claim one terminal outcome. Interrupt before database cleanup to stop a stalled provider.
        private void stop(ErrorCode code) {
            synchronized (this) {
                if (terminal) return;
                terminal = true;
            }
            active.remove(key, this);
            if (Thread.currentThread() != worker) worker.interrupt();
            try {
                conversations.stop(turn, code != null);
                if (code != null) {
                    String message = switch (code) {
                        case AI_OUTPUT_INCOMPLETE -> turn.input().language().equals("km")
                                ? "ចម្លើយមិនពេញលេញទេ ដោយសារដល់កម្រិតប្រវែង។"
                                : "Response incomplete. Output limit reached.";
                        case AI_TIMEOUT -> "Chat timed out";
                        case AI_RATE_LIMITED -> "Chat limit reached";
                        default -> "Chat unavailable";
                    };
                    synchronized (output) {
                        send(emitter, new ChatEvent.Error(turn.clientMessageId(), ++seq, ErrorResponse.of(code, message)));
                    }
                }
            } catch (UncheckedIOException ignored) {
                // The caller disconnected before the terminal event.
            } finally {
                emitter.complete();
            }
        }

    }

    private static class Unavailable extends ApiException {
        Unavailable() {
            super(ErrorCode.AI_UNAVAILABLE, "Chat unavailable");
        }
    }
}
