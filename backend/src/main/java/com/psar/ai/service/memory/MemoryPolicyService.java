package com.psar.ai.service.memory;

import com.psar.ai.config.AiProperties;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.ai.service.tool.Actor;
import com.psar.common.exception.*;
import com.psar.common.web.PageResponse;
import com.psar.messaging.event.DomainEvent;
import com.psar.messaging.event.Route;
import com.psar.messaging.outbox.OutboxPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.*;

@Service
@RequiredArgsConstructor
public class MemoryPolicyService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final org.springframework.context.ApplicationEventPublisher events;
    private final Actor.Resolver actors;
    private final OutboxPublisher outbox;
    private final MemoryStores stores;
    private final AiProperties ai;
    @Value("${app.ai.memory.personal-enabled:false}") private boolean enabled;
    @Value("${app.messaging.enabled:false}") private boolean messaging;
    @Value("${app.ai.memory.min-similarity:0.75}") private double threshold;

    public record Consent(boolean enabled, boolean available) {}
    public record Item(UUID id, String kind, String value, long revision, Instant expiresAt) {}
    private static final List<String> BRANDS = List.of("Samsung","Lenovo","Apple","Dell","Asus","Acer","HP","Xiaomi");
    private static final String LIVE = """
             from ai_memory_items i join ai_memory_consent c on i.user_id=c.user_id
             join chat_messages m on m.id=i.source_id
             join chat_conversations h on h.id=m.conversation_id and h.user_id=i.user_id
             where i.user_id=? and i.actor_role=? and m.actor_role=i.actor_role and m.status='COMPLETED'
             and m.role='ASSISTANT' and not i.deleted and i.expires_at>current_timestamp
             and c.enabled and c.expires_at>current_timestamp and c.revision=i.consent_revision
            """;

    public boolean available() {
        return ai.enabled() && enabled && messaging && (stores.brandsEnabled() || stores.episodesEnabled());
    }

    private OffsetDateTime now() { return OffsetDateTime.now(clock); }

    public Consent consent(long user) {
        actors.requireActive(user);
        boolean opted = jdbc.queryForObject("""
                select exists(select 1 from ai_memory_consent where user_id=? and enabled and expires_at>current_timestamp)
                """, Boolean.class, user);
        return new Consent(opted, available());
    }

    private void lock(long user) {
        jdbc.queryForList("select user_id from ai_memory_consent where user_id=? for update", Long.class, user);
    }

    @Transactional
    public Consent consent(long user, boolean allow) {
        actors.requireActive(user);
        if (allow && !available()) throw new ForbiddenException("Personal memory is disabled");
        jdbc.update("insert into ai_memory_consent(user_id) values (?) on conflict do nothing", user);
        lock(user);
        if (allow && consent(user).enabled()) return consent(user);
        clear(user);
        jdbc.update("update ai_memory_consent set enabled=?, expires_at=? where user_id=?", allow, now().plusDays(90), user);
        return consent(user);
    }

    @Transactional
    public void forgetAll(long user) {
        actors.requireActive(user);
        lock(user);
        clear(user);
    }

    private void clear(long user) {
        jdbc.update("update ai_memory_consent set revision=revision+1 where user_id=?", user);
        for (UUID id : jdbc.queryForList("select id from ai_memory_items where user_id=? and not deleted", UUID.class, user)) {
            erase(id);
        }
        invalidate(user);
    }

    private void invalidate(long user) {
        var snapshots = jdbc.query("select id,memory_revision from chat_conversations where user_id=?",
                (r,n) -> new MemoryManager.Invalidated(user,r.getObject(1,UUID.class),r.getLong(2)),user);
        snapshots.forEach(events::publishEvent);
        jdbc.update("""
                update chat_conversations set memory_revision=memory_revision+1,
                    memory_floor=coalesce((select max(position) from chat_messages where conversation_id=chat_conversations.id),0)
                where user_id=?
                """, user);
    }

    @org.springframework.scheduling.annotation.Scheduled(fixedDelayString="PT15M")
    @net.javacrumbs.shedlock.spring.annotation.SchedulerLock(name="ai.memory.expire")
    @Transactional
    public void purgeExpired() {
        for (UUID id : jdbc.queryForList("""
                select i.id from ai_memory_items i where not i.deleted and
                   (i.expires_at<=current_timestamp or i.source_id is null or not exists (
                       select 1 from ai_memory_consent c where c.user_id=i.user_id and c.enabled
                       and c.revision=i.consent_revision and c.expires_at>current_timestamp))
                order by i.id limit 250 for update skip locked
                """, UUID.class)) erase(id);
    }

    private void erase(UUID id) {
        jdbc.update("delete from ai_episodic_memories where id=?", id);
        jdbc.update("update ai_memory_items set deleted=true,value_text=null,revision=revision+1 where id=?", id);
        publish(id);
    }

    public PageResponse<Item> items(long user, Pageable requested) {
        String role = actors.requireActive(user).role().name();
        var page = PageRequest.of(requested.getPageNumber(), Math.min(requested.getPageSize(),100));
        long count = jdbc.queryForObject("select count(*)" + LIVE, Long.class, user, role);
        var rows = jdbc.query("select i.id,i.kind,i.value_text,i.revision,i.expires_at" + LIVE
                + " order by i.updated_at desc,i.id limit ? offset ?", (r,n) -> new Item(r.getObject(1,UUID.class),
                r.getString(2),r.getString(3),r.getLong(4),r.getTimestamp(5).toInstant()),
                user,role,page.getPageSize(),page.getOffset());
        return PageResponse.from(new PageImpl<>(rows,page,count));
    }

    @Transactional
    public void change(long user, UUID id, String value, long revision) {
        String role = actors.requireActive(user).role().name();
        lock(user);
        var kinds = jdbc.queryForList("select i.kind" + LIVE + " and i.id=?", String.class,user,role,id);
        if (kinds.isEmpty()) throw NotFoundException.of("Memory");
        if (value == null) erase(id);
        else {
            if (!available() || !kinds.getFirst().equals("BRAND") || !BRANDS.contains(value))
                throw new BadRequestException("Unsupported preference");
            if (jdbc.update("""
                    update ai_memory_items set value_text=?,revision=revision+1,updated_at=current_timestamp
                    where id=? and revision=? and not deleted
                    """, value,id,revision) != 1) throw new ConflictException("Memory changed");
            publish(id);
        }
        invalidate(user);
    }

    private void publish(UUID id) {
        jdbc.update("""
                insert into ai_memory_jobs(item_id,revision)
                select id,revision from ai_memory_items where id=?
                """, id);
        var job = jdbc.queryForObject("""
                select j.id from ai_memory_jobs j join ai_memory_items i on i.id=j.item_id and j.revision=i.revision
                where i.id=?
                """, Long.class, id);
        outbox.publish(new DomainEvent(Route.MEMORY_EXTRACT,new DomainEvent.MemoryJob(job)));
    }

    static String brandCommand(String text) {
        for (String brand : BRANDS) {
            if (text.equalsIgnoreCase("remember brand " + brand) || text.equalsIgnoreCase("ចងចាំម៉ាក " + brand)) return brand;
        }
        return null;
    }

    static String episode(String text) {
        if (!SessionState.laptop(text)) return null;
        return text.toLowerCase(Locale.ROOT).contains("java")
                ? "Searched for a laptop for Java development" : "Searched for a laptop";
    }

    /** Called in the transaction that finishes a reply. No network access here. */
    public void enqueue(Turn turn) {
        if (!available()) return;
        String brand = brandCommand(turn.input().text());
        String summary = episode(turn.input().text());
        boolean fact = brand != null;
        if (fact ? !stores.brandsEnabled() : !stores.episodesEnabled() || summary == null) return;
        long user = turn.actor().userId();
        String role = turn.actor().role().name();
        lock(user);
        var revisions = jdbc.queryForList("""
                select c.revision from ai_memory_consent c join chat_messages m on m.id=?
                join chat_conversations h on h.id=m.conversation_id and h.user_id=c.user_id
                where c.user_id=? and c.enabled and c.expires_at>current_timestamp and m.position>h.memory_floor
                """,Long.class,turn.replyId(),user);
        if (revisions.isEmpty()) return;
        if (fact) {
            var existing = jdbc.queryForList("""
                    select id from ai_memory_items where user_id=? and actor_role=? and kind='BRAND'
                    """,UUID.class,user,role);
            if (!existing.isEmpty()) {
                var id = existing.getFirst();
                jdbc.update("""
                        update ai_memory_items set value_text=?,source_id=?,consent_revision=?,revision=revision+1,
                            deleted=false,updated_at=current_timestamp,expires_at=? where id=?
                        """,brand,turn.replyId(),revisions.getFirst(),now().plusDays(90),id);
                publish(id);
                return;
            }
        }
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into ai_memory_items(id,user_id,actor_role,kind,source_id,consent_revision,revision,value_text,expires_at)
                values (?,?,?,?,?,?,1,?,?)
                """,id,user,role,fact?"BRAND":"EPISODE",turn.replyId(),revisions.getFirst(),
                fact?brand:summary,now().plusDays(90));
        publish(id);
    }

    String recall(Turn turn) {
        if (!available()) return "";
        long user = turn.actor().userId();
        String role = turn.actor().role().name();
        StringBuilder data = new StringBuilder();
        if (stores.brandsEnabled() && brandCommand(turn.input().text()) == null) {
            try {
                var facts = jdbc.query("select i.id,i.revision,i.value_text" + LIVE + " and i.kind='BRAND' limit 1",
                        (r,n) -> new Item(r.getObject(1,UUID.class),"BRAND",r.getString(3),r.getLong(2),null),user,role);
                for (var item : facts) {
                    String value = stores.brand(user,item.id(),item.revision());
                    if (BRANDS.contains(value) && value.equals(item.value()) &&
                            jdbc.queryForObject("select count(*)" + LIVE + " and i.id=? and i.revision=?",
                                    Long.class,user,role,item.id(),item.revision()) == 1) data.append("\nPreferred brand: ").append(value);
                }
            } catch (RuntimeException unavailable) { /* Skip unavailable preferences. */ }
        }
        if (stores.episodesEnabled() && consent(user).enabled()) {
            try {
                String query = stores.vector(turn.input().text());
                var summaries = jdbc.queryForList("""
                        with eligible as materialized (
                          select e.summary,e.embedding from ai_episodic_memories e
                          join ai_memory_items i on i.id=e.id and i.revision=e.revision
                          join chat_messages m on m.id=e.source_id and m.status='COMPLETED' and m.actor_role=e.actor_role
                          and m.conversation_id=e.conversation_id and m.role='ASSISTANT'
                          join ai_memory_consent c on c.user_id=e.user_id and c.enabled and c.revision=e.consent_revision
                          where e.user_id=? and e.actor_role=? and e.embedding_model=? and not i.deleted
                          and i.user_id=e.user_id and i.source_id=e.source_id and i.actor_role=e.actor_role
                          and i.consent_revision=e.consent_revision and e.expires_at>now() and c.expires_at>now()
                        ) select summary from eligible where 1-(embedding <=> cast(? as vector))>=?
                        order by embedding <=> cast(? as vector) limit 5
                        """,String.class,user,role,stores.model(),query,threshold,query);
                summaries.stream().distinct().forEach(s -> data.append("\nPrior search: ").append(s));
            } catch (RuntimeException unavailable) { /* Fall back to short-term memory. */ }
        }
        return data.toString();
    }
}
