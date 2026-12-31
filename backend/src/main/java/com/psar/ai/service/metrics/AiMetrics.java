package com.psar.ai.service.metrics;

import com.psar.ai.service.cost.CostLedger;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.ForbiddenException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;

/** All cost amounts are USD estimates. Only fixed aggregate projections leave this service. */
@Service
public class AiMetrics {
    private final JdbcTemplate jdbc;
    private final Actor.Resolver actors;
    private final Clock clock;
    private final CacheCounters cache;
    private final CostLedger ledger;
    private final Thresholds thresholds;

    public record Thresholds(int budgetPercent, int failurePercent, long providerP95Ms) {}
    public record Summary(String name, long requests, long successes, long failures, long blocked, long limited,
                          long input, Long cached, long output, BigDecimal spend, BigDecimal held,
                          long unknown, long unreserved, Long p50, Long p95, Long p99) {}
    public record Day(LocalDate date, BigDecimal spend, long unknown) {}
    /** Admitted inference turns today. Unknown includes incomplete or unreported cache usage. */
    public record ProviderCache(long hits, long misses, long unknown) {}
    public record Report(Instant asOf, BigDecimal dailyLimit, BigDecimal remaining,
                         Summary today, List<Summary> routes, List<Summary> models, List<Summary> cohorts,
                         List<Day> days, CacheCounters.Snapshot cache, ProviderCache providerCache,
                         Thresholds thresholds) {}

    public AiMetrics(JdbcTemplate jdbc, Actor.Resolver actors, Clock clock, CacheCounters cache, CostLedger ledger,
                     @Value("${app.ai.metrics.budget-percent:80}") int budget,
                     @Value("${app.ai.metrics.failure-percent:5}") int failures,
                     @Value("${app.ai.metrics.provider-p95-ms:3000}") long latency) {
        this.jdbc = jdbc;
        this.actors = actors;
        this.clock = clock;
        this.cache = cache;
        this.ledger = ledger;
        this.thresholds = new Thresholds(budget, failures, latency);
    }

    private static final String SUMMARY = """
            select %s as label, count(*) as requests,
              count(case when status='SUCCESS' then 1 end) as successes,
              count(case when status='FAILED' then 1 end) as failures,
              count(case when status='BLOCKED' then 1 end) as blocked,
              count(case when error_code='429' then 1 end) as limited,
              coalesce(sum(input_tokens),0) as input_count,
              cast(case when count(cached_tokens) = count(*) then sum(cached_tokens) end as bigint) as cached_count,
              coalesce(sum(output_tokens),0) as output_count,
              coalesce(sum(estimated_usd),0) as spend,
              coalesce(sum(case when estimated_usd is null then reserved_usd end),0) as held,
              count(case when not settled then 1 end) as unknown_count,
              count(case when estimated_usd is null and reserved_usd is null then 1 end) as unreserved,
              percentile_disc(0.50) within group (order by case when status='SUCCESS' then latency_ms end) as p50,
              percentile_disc(0.95) within group (order by case when status='SUCCESS' then latency_ms end) as p95,
              percentile_disc(0.99) within group (order by case when status='SUCCESS' then latency_ms end) as p99
            from ai_usage where created_at >= ? and created_at < ? %s
            """;

    // No request-provided column names or filters.
    private enum Group { ALL, ROUTE, MODEL, COHORT }

    private List<Summary> summarize(Group group, Instant start, Instant end) {
        String sql = SUMMARY.formatted(group == Group.ALL ? "'all'" : group.name(),
                group == Group.ALL ? "" : "group by " + group.name() + " order by requests desc, label");
        return jdbc.query(sql, (rs, row) -> new Summary(rs.getString("label"), rs.getLong("requests"),
                rs.getLong("successes"), rs.getLong("failures"), rs.getLong("blocked"), rs.getLong("limited"),
                rs.getLong("input_count"), rs.getObject("cached_count", Long.class), rs.getLong("output_count"),
                rs.getBigDecimal("spend"), rs.getBigDecimal("held"), rs.getLong("unknown_count"),
                rs.getLong("unreserved"), rs.getObject("p50", Long.class), rs.getObject("p95", Long.class),
                rs.getObject("p99", Long.class)), start.atOffset(ZoneOffset.UTC), end.atOffset(ZoneOffset.UTC));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Report report(long admin) {
        if (actors.requireActive(admin).role() != Actor.Role.ADMIN)
            throw new ForbiddenException("AI metrics unavailable");
        Instant now = clock.instant();
        var today = now.atOffset(ZoneOffset.UTC).toLocalDate();
        Instant start = today.atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant end = today.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Summary total = summarize(Group.ALL, start, end).getFirst();
        BigDecimal limit = ledger.dailyLimitUsd();
        BigDecimal remaining = limit == null || total.unreserved() > 0 ? null
                : limit.subtract(total.spend()).subtract(total.held()).max(BigDecimal.ZERO);
        List<Day> days = jdbc.query("""
                select floor(extract(epoch from created_at) / 86400) as utc_day,
                  coalesce(sum(estimated_usd),0) as spend, count(case when not settled then 1 end) as unknown_count
                from ai_usage where created_at >= ? and created_at < ?
                group by floor(extract(epoch from created_at) / 86400) order by utc_day
                """, (rs, row) -> new Day(LocalDate.ofEpochDay(rs.getLong("utc_day")), rs.getBigDecimal("spend"),
                rs.getLong("unknown_count")), today.minusDays(6).atStartOfDay().atOffset(ZoneOffset.UTC),
                end.atOffset(ZoneOffset.UTC));
        ProviderCache providerCache = jdbc.queryForObject("""
                select count(case when cached_tokens > 0 then 1 end),
                  count(case when cached_tokens = 0 and input_tokens > 0 then 1 end),
                  count(case when cached_tokens is null or input_tokens is null or input_tokens = 0 then 1 end)
                from ai_usage where created_at >= ? and created_at < ?
                  and route <> 'LOCAL' and status <> 'BLOCKED'
                """, (rs, row) -> new ProviderCache(rs.getLong(1), rs.getLong(2), rs.getLong(3)),
                start.atOffset(ZoneOffset.UTC), end.atOffset(ZoneOffset.UTC));
        return new Report(now, limit, remaining, total, summarize(Group.ROUTE, start, end),
                summarize(Group.MODEL, start, end), summarize(Group.COHORT, start, end),
                days, cache.snapshot(), providerCache, thresholds);
    }
}
