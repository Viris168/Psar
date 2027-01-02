package com.psar.ai.service.cost;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.OutputBudget;
import com.psar.ai.service.cost.CostSettings.Price;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ApiException;
import com.psar.common.exception.ErrorCode;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.google.genai.metadata.GoogleGenAiUsage;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Atomically reserve a stream before inference. No network calls run inside accounting transactions. */
@Service
@EnableConfigurationProperties(CostSettings.class)
public class CostLedger {
    private static final System.Logger LOG = System.getLogger(CostLedger.class.getName());
    private static final ThreadLocal<Call> CURRENT = new ThreadLocal<>();
    private static final Price LOCAL = Price.parse("local:0:0:0");
    private final AiProperties ai;
    private final CostSettings settings;
    private final Price standard;
    private final Price fast;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;

    public CostLedger(AiProperties ai, CostSettings settings, JdbcTemplate db, PlatformTransactionManager manager) {
        if (!settings.enabled() && (settings.moneyCapped() || settings.requestTokens() > 0
                || settings.userDailyTokens() > 0 || settings.conversationTokens() > 0))
            throw new IllegalArgumentException("Budget limits require ai.cost.enabled");
        this.ai = ai;
        this.settings = settings;
        this.standard = Price.parse(settings.defaultPrice());
        this.fast = Price.parse(settings.fastPrice());
        this.db = db;
        tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public BigDecimal dailyLimitUsd() {
        return settings.enabled() && settings.dailyUsd().signum() > 0 ? settings.dailyUsd() : null;
    }

    public boolean localRepliesEnabled() { return settings.localRepliesEnabled(); }

    public boolean adaptiveOutputEnabled() { return settings.adaptiveOutputEnabled(); }

    public int outputTokens(OutputBudget.Kind kind) {
        if (!settings.adaptiveOutputEnabled()) return ai.maxOutputTokens();
        int chosen = switch (kind) {
            case GLOBAL -> ai.maxOutputTokens();
            case POLICY_SELECTOR -> settings.policySelectorTokens();
            case SIMPLE -> settings.simpleOutputTokens();
            case COMPARISON -> settings.comparisonOutputTokens();
            case COMPLEX -> settings.complexOutputTokens();
        };
        return Math.min(ai.maxOutputTokens(), chosen);
    }

    public Turn turn(Actor.Turn key) {
        return new Turn(key);
    }

    /** Capture on the streaming worker before dispatching any reactive callbacks. */
    public static Consumer<ChatResponse> observer() {
        var current = CURRENT.get();
        return current == null ? ignored -> {} : current::observe;
    }

    public static boolean policySelector() {
        var current = CURRENT.get();
        return current != null && current.selector;
    }

    public static String model() {
        var current = CURRENT.get();
        return current != null && current.route.equals("FAST") ? current.model : null;
    }

    /** Actual provider ceiling used for the same reservation. Capture on the worker thread. */
    public static Integer maxOutputTokens() {
        var current = CURRENT.get();
        return current == null ? null : current.maxOutputTokens;
    }

    private static final class Blocked extends ApiException {
        Blocked() { super(ErrorCode.AI_RATE_LIMITED, "Inference budget unavailable"); }
    }

    public record CacheHit(long tokens) {}

    private record Tokens(long input, Long cached, long output) {}

    private static final class Call {
        final String model, route;
        final Price price;
        final int maxOutputTokens;
        boolean selector;
        volatile Tokens tokens;
        volatile boolean inconsistent;
        Call(String model, String route, Price price, int maxOutputTokens) {
            this.model = model;
            this.route = route;
            this.price = price;
            this.maxOutputTokens = maxOutputTokens;
        }

        void observe(ChatResponse response) {
            if (response == null || response.getMetadata() == null) return;
            var usage = response.getMetadata().getUsage();
            if (usage == null || usage.getPromptTokens() == null || usage.getCompletionTokens() == null) return;
            long input = usage.getPromptTokens();
            long output = usage.getCompletionTokens();
            if (input <= 0 || output < 0) return;
            Long cached = null;
            if (usage.getNativeUsage() instanceof CacheHit hit) cached = hit.tokens();
            if (usage instanceof GoogleGenAiUsage g) {
                if (g.getCachedContentTokenCount() != null) cached = g.getCachedContentTokenCount().longValue();
                if (g.getThoughtsTokenCount() != null) output += g.getThoughtsTokenCount();
            }
            if (cached != null && (cached < 0 || cached > input)) {
                inconsistent = true;
                return;
            }
            // Final usage metadata is cumulative. Do not sum repeated chunks.
            if (usage.getTotalTokens() != null) output = Math.max(output, usage.getTotalTokens() - input);
            // A regressed cumulative frame cannot establish a final charge. Retain the reservation.
            var previous = tokens;
            if (previous != null && (input < previous.input || output < previous.output)) {
                inconsistent = true;
                return;
            }
            tokens = new Tokens(input, cached, output);
        }
    }

    private boolean paid() { return ai.provider() != AiProperties.Provider.OLLAMA; }

    private Call route(List<Message> messages, String cohort, int maxOutputTokens) {
        if (!paid()) return new Call(ai.chatModel(), "DEFAULT", LOCAL, maxOutputTokens);
        if (cohort.equals("TREATMENT") && !settings.fastModel().isBlank()
                && messages.size() == 2 && messages.getFirst() instanceof SystemMessage
                && messages.getLast() instanceof UserMessage user
                && user.getText().strip().matches("(?iu)(hi|hello|thanks|thank you|សួស្តី|អរគុណ)[.!។]?"))
            return new Call(settings.fastModel(), "FAST", fast, maxOutputTokens);
        return new Call(ai.chatModel(), "DEFAULT", standard, maxOutputTokens);
    }

    public final class Turn {
        private final Actor.Turn key;
        private final UUID id = UUID.randomUUID();
        private final long start = System.nanoTime();
        private final String cohort;
        private Call call;
        private boolean admitted, finished, usageRecovered;
        private String error;

        public UUID id() { return id; }

        private Turn(Actor.Turn key) {
            this.key = key;
            cohort = settings.cohort(key.conversationId());
        }

        public ChatProvider wrap(ChatProvider provider) {
            return wrap(provider, OutputBudget.Kind.GLOBAL);
        }

        /** A selector may request one correction before any text is streamed to the user.
         * Settle the rejected answer first so the next reservation uses the actual balance. */
        public ChatProvider selector(ChatProvider provider, Runnable beforeRetry) {
            var first = wrap(provider, OutputBudget.Kind.POLICY_SELECTOR);
            return new ChatProvider() {
                private int attempts;

                @Override public void stream(List<Message> messages, Consumer<String> delta) {
                    if (++attempts == 1) {
                        first.stream(messages, delta);
                        return;
                    }
                    if (attempts != 2 || finished || call == null || error != null) throw new Blocked();
                    beforeRetry.run();
                    finish(false);
                    var retry = turn(key);
                    boolean completed = false;
                    try {
                        retry.wrap(provider, OutputBudget.Kind.POLICY_SELECTOR).stream(messages, delta);
                        completed = true;
                    } finally {
                        retry.finish(completed);
                    }
                }
            };
        }

        public ChatProvider wrap(ChatProvider provider, OutputBudget.Kind kind) {
            return (messages, delta) -> {
                if (finished || call != null) throw new Blocked();
                call = route(messages, cohort, outputTokens(kind));
                call.selector = kind == OutputBudget.Kind.POLICY_SELECTOR;
                boolean disabled = paid() && !settings.paidEnabled();
                if (settings.enabled()) {
                    admitted = reserve(id, key, call, cohort, disabled);
                    if (!admitted) throw new Blocked();
                } else if (disabled) throw new Blocked();
                CURRENT.set(call);
                try {
                    provider.stream(messages, delta);
                } catch (RuntimeException failure) {
                    // A failed answer and settled billing can coexist only after an
                    // explicit provider terminator with consistent bounded final counts.
                    var t = call.tokens;
                    usageRecovered = ai.provider() == AiProperties.Provider.DEEPSEEK
                            && failure instanceof OutputBudget.Incomplete incomplete && incomplete.providerDone()
                            && t != null && t.input <= ai.maxContextTokens() && t.cached != null
                            && t.output > 0 && t.output <= call.maxOutputTokens;
                    error = code(failure);
                    throw failure;
                } finally {
                    CURRENT.remove();
                }
            };
        }

        /** Never make a completed store action depend on an analytics write. */
        public void finish(boolean success) {
            if (finished || !settings.enabled()) return;
            finished = true;
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
            String status = success && error == null ? "SUCCESS" : "FAILED";
            try {
                if (call == null) {
                    db.update("""
                        insert into ai_usage(id,user_id,conversation_id,model,route,cohort,
                          reserved_usd,input_tokens,cached_tokens,output_tokens,estimated_usd,latency_ms,status,settled)
                        values (?,?,?,'local','LOCAL',?,0,0,0,0,0,?,?,true)
                        """, id, key.userId(), key.conversationId(), cohort, elapsed, status);
                } else if (admitted) {
                    var t = (error == null || usageRecovered) && !call.inconsistent ? call.tokens : null;
                    BigDecimal cost = !paid() ? BigDecimal.ZERO : t == null || call.price == null ? null
                            : t.cached == null ? call.price.unknownCacheUsd(t.input, t.output)
                            : call.price.usd(t.input, t.cached, t.output);
                    db.update("""
                        update ai_usage set input_tokens=?,cached_tokens=?,output_tokens=?,estimated_usd=?,
                          latency_ms=?,status=?,error_code=?,settled=? where id=? and status='RESERVED'
                        """, t == null ? null : t.input, t == null ? null : t.cached, t == null ? null : t.output,
                            cost, elapsed, status, error, t != null && cost != null, id);
                }
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Accounting update failed for request {0}", id);
            }
        }
    }

    private static String code(Throwable failure) {
        for (Throwable e = failure; e != null; e = e.getCause()) {
            if (e instanceof com.google.genai.errors.ApiException api) return String.valueOf(api.code());
            if (e instanceof org.springframework.web.reactive.function.client.WebClientResponseException http)
                return String.valueOf(http.getStatusCode().value());
            if (e instanceof org.springframework.web.client.RestClientResponseException http)
                return String.valueOf(http.getStatusCode().value());
            if (e instanceof OutputBudget.Incomplete) return "OUTPUT_INCOMPLETE";
            if (e instanceof InterruptedException) return "INTERRUPTED";
        }
        return "OTHER";
    }

    private boolean reserve(UUID id, Actor.Turn key, Call call, String cohort, boolean disabled) {
        long tokens = (long) ai.maxContextTokens() + call.maxOutputTokens;
        var p = call.price;
        BigDecimal usd = p == null ? null : p.unknownCacheUsd(ai.maxContextTokens(), call.maxOutputTokens);
        return Boolean.TRUE.equals(tx.execute(ignored -> {
            // All instances share one short admission lock. Reads after waiting see committed reservations.
            db.execute("select pg_advisory_xact_lock(113050001)");
            var now = db.queryForObject("select clock_timestamp()", OffsetDateTime.class);
            boolean blocked = disabled || exceeds(settings.requestTokens(), tokens)
                    || paid() && settings.moneyCapped() && usd == null
                    || wouldExceed(key, now, tokens, usd);
            db.update("""
                insert into ai_usage(id,created_at,user_id,conversation_id,model,route,cohort,price_snapshot,
                  reserved_tokens,reserved_usd,status,error_code,estimated_usd,input_tokens,cached_tokens,
                  output_tokens,settled) values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
                """, id, now, key.userId(), key.conversationId(), call.model, call.route, cohort,
                    p == null ? null : p.snapshot(), blocked ? 0L : tokens, blocked ? BigDecimal.ZERO : usd,
                    blocked ? "BLOCKED" : "RESERVED", blocked ? (disabled ? "DISABLED" : "BUDGET") : null,
                    blocked ? BigDecimal.ZERO : null, blocked ? 0 : null, blocked ? 0 : null,
                    blocked ? 0 : null, blocked);
            return !blocked;
        }));
    }

    private boolean wouldExceed(Actor.Turn key, OffsetDateTime now, long tokens, BigDecimal usd) {
        if (settings.userDailyTokens() == 0 && settings.conversationTokens() == 0 && !settings.moneyCapped())
            return false;
        var midnight = now.toInstant().atOffset(java.time.ZoneOffset.UTC).toLocalDate()
                .atStartOfDay().atOffset(java.time.ZoneOffset.UTC);
        if (paid() && settings.dailyUsd().signum() > 0 &&
                exceedsScope("created_at >= ?", 0, settings.dailyUsd(), tokens, usd, midnight)) return true;
        if (exceedsScope("user_id=? and created_at >= ?", settings.userDailyTokens(), settings.userDailyUsd(),
                tokens, usd, key.userId(), midnight)) return true;
        return exceedsScope("user_id=? and conversation_id=?", settings.conversationTokens(),
                settings.conversationUsd(), tokens, usd, key.userId(), key.conversationId());
    }

    private boolean exceedsScope(String where, long tokenLimit, BigDecimal limit, long tokens,
                                 BigDecimal usd, Object... params) {
        if (tokenLimit == 0 && (!paid() || limit.signum() == 0)) return false;
        return Boolean.TRUE.equals(db.queryForObject("""
                select coalesce(sum(coalesce(input_tokens+output_tokens,reserved_tokens)),0),
                  coalesce(sum(coalesce(estimated_usd,reserved_usd)),0),
                  count(*) filter(where estimated_usd is null and reserved_usd is null)
                from ai_usage where
                """ + where, (rs, row) -> exceeds(tokenLimit, rs.getLong(1) + tokens)
                || paid() && limit.signum() > 0 && (rs.getLong(3) > 0
                || rs.getBigDecimal(2).add(usd).compareTo(limit) > 0), params));
    }

    private static boolean exceeds(long limit, long amount) { return limit > 0 && amount > limit; }
}
