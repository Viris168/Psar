package com.psar.ai.service.action;

import com.psar.user.service.UserLookupService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiProperties;
import com.psar.ai.config.AiRollout;
import com.psar.ai.service.tool.Actor;
import com.psar.audit.service.AuditService;
import com.psar.common.exception.*;
import com.psar.inventory.dto.request.CreatePurchaseOrderRequest;
import com.psar.inventory.dto.request.PurchaseOrderItemRequest;
import com.psar.inventory.service.PurchaseOrderService;
import com.psar.inventory.service.StockService;
import com.psar.inventory.service.SupplierService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;

@Service
@RequiredArgsConstructor
public class PurchaseActions implements Proposals, Proposals.Decisions {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final Actor.Resolver actors;
    private final UserLookupService users;
    private final SupplierService suppliers;
    private final StockService stock;
    private final PurchaseOrderService purchases;
    private final AuditService audit;
    private final Clock clock;
    private final AiRollout rollout;
    private final AiProperties ai;
    private static final String SELECT = """
            select id,payload,status,expires_at,po_no from ai_pending_actions
            where user_id=? and action_type='CREATE_PURCHASE_ORDER'
            """;

    public void authorize(long user) {
        rollout.requireProposals();
        if (!ai.enabled() || !actors.requireActive(user).allows(Actor.Capability.PURCHASE_PROPOSAL))
            throw new ForbiddenException("Purchase proposals unavailable");
    }

    private Summary read(ResultSet row, int index) throws SQLException {
        try {
            var expiry = row.getTimestamp("expires_at").toInstant();
            var status = Status.valueOf(row.getString("status"));
            if (status == Status.WAITING && !expiry.isAfter(clock.instant())) status = Status.EXPIRED;
            return new Summary(row.getObject("id",UUID.class),mapper.readValue(row.getString("payload"),Draft.class),
                    status,expiry,row.getString("po_no"));
        } catch (JsonProcessingException invalid) {
            throw new IllegalStateException("Invalid stored purchase proposal",invalid);
        }
    }

    private void validateAvailability(Draft draft) {
        suppliers.requireActiveId(draft.supplierId());
        for (var line : draft.items()) {
            if (!stock.product(line.productId()).active()) throw new ConflictException("Product unavailable");
        }
    }

    public Summary lookup(Actor.Turn turn) {
        // History stays readable during a pause, without an actionable draft.
        if (rollout.purchaseProposalsPaused() || !ai.enabled()) return null;
        authorize(turn.userId());
        return jdbc.query(SELECT+" and conversation_id=? and client_message_id=?",this::read,
                turn.userId(),turn.conversationId(),turn.clientMessageId()).stream().findFirst().orElse(null);
    }

    @Override
    @Transactional
    public Summary propose(Actor.Turn turn, Draft draft) {
        authorize(turn.userId());
        var owned = jdbc.queryForList("""
                select id from chat_conversations where id=? and user_id=? for update
                """,UUID.class,turn.conversationId(),turn.userId());
        if (owned.isEmpty()) throw NotFoundException.of("Conversation");
        var existing = lookup(turn);
        if (existing != null) {
            if (!existing.draft().equals(draft)) throw new ConflictException("Proposal cannot be edited");
            return existing;
        }
        if (!Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from chat_messages where conversation_id=? and client_message_id=?
                    and role='ASSISTANT' and status='COMPLETED' and tool_name='PURCHASE_PROPOSAL'
                    and actor_role=?)
                """,Boolean.class,turn.conversationId(),turn.clientMessageId(),
                actors.requireActive(turn.userId()).role().name()))) throw NotFoundException.of("Proposal turn");
        validateAvailability(draft);
        var id = UUID.randomUUID();
        var now = OffsetDateTime.now(clock);
        try {
            jdbc.update("""
                    insert into ai_pending_actions(id,conversation_id,user_id,client_message_id,action_type,
                        payload,created_at,expires_at) values (?,?,?,?,'CREATE_PURCHASE_ORDER',cast(? as jsonb),?,?)
                    """,id,turn.conversationId(),turn.userId(),turn.clientMessageId(),
                    mapper.writeValueAsString(draft),now,now.plusMinutes(15));
        } catch (JsonProcessingException invalid) {
            throw new BadRequestException("Invalid proposal");
        }
        return lookup(turn);
    }

    public record Review(Summary proposal, String supplier, Map<UUID,String> products) {}

    @Transactional(readOnly=true)
    public List<Review> waiting(long user) {
        authorize(user);
        var proposals = jdbc.query(SELECT+" and status='WAITING' and expires_at>? order by expires_at,id limit 20",
                this::read,user,OffsetDateTime.now(clock));
        return proposals.stream().map(p -> {
            var names = new LinkedHashMap<UUID,String>();
            for (var item : p.draft().items()) names.put(item.productId(), stock.product(item.productId()).name());
            return new Review(p,suppliers.get(p.draft().supplierId()).name(),names);
        }).toList();
    }

    @Override
    @Transactional
    public Summary confirm(Actor actor, UUID id, List<Cost> costs) {
        return decide(actor.userId(),id,true,costs);
    }

    @Override
    @Transactional
    public Summary reject(Actor actor, UUID id) {
        return decide(actor.userId(),id,false,List.of());
    }

    private Summary decide(long user, UUID id, boolean confirm, List<Cost> costs) {
        authorize(user);
        var p = jdbc.query(SELECT+" and id=? for update",this::read,user,id).stream()
                .findFirst().orElseThrow(() -> NotFoundException.of("Proposal"));
        String currentRole = users.lockActiveRole(user).orElseThrow(ForbiddenException::accountDisabled);
        if (!new Actor(user, Actor.Role.valueOf(currentRole)).allows(Actor.Capability.PURCHASE_PROPOSAL))
            throw new ForbiddenException("Purchase permission removed");
        if (p.status()==Status.EXPIRED || (p.status()==Status.WAITING && !p.expiresAt().isAfter(clock.instant()))) {
            jdbc.update("update ai_pending_actions set status='EXPIRED' where id=? and status='WAITING'",id);
            return new Summary(id,p.draft(),Status.EXPIRED,p.expiresAt(),null);
        }
        if (p.status()!=Status.WAITING) return p;
        if (!confirm) return save(p,Status.REJECTED,null);
        if (costs==null || costs.size()!=p.draft().items().size()) throw new BadRequestException("Supply one cost per product");
        var prices = new HashMap<UUID,BigDecimal>();
        for (Cost cost : costs) {
            if (cost==null || cost.unitCost()==null || cost.unitCost().signum()<0 || cost.unitCost().scale()>2
                    || cost.unitCost().precision()-cost.unitCost().scale()>10
                    || prices.put(cost.productId(),cost.unitCost())!=null) throw new BadRequestException("Invalid unit costs");
        }
        var lines = p.draft().items().stream().map(item -> {
            if (!prices.containsKey(item.productId())) throw new BadRequestException("Product mismatch");
            return new PurchaseOrderItemRequest(item.productId(),item.quantity(),prices.get(item.productId()));
        }).toList();
        var total = lines.stream().map(line -> line.unitCost().multiply(BigDecimal.valueOf(line.quantity())))
                .reduce(BigDecimal.ZERO,BigDecimal::add);
        if (total.compareTo(new BigDecimal("9999999999.99"))>0) throw new BadRequestException("Order total too large");
        validateAvailability(p.draft());
        if (!p.expiresAt().isAfter(clock.instant())) return save(p,Status.EXPIRED,null);
        var po = purchases.create(new CreatePurchaseOrderRequest(p.draft().supplierId(),null,lines),user);
        audit.recordAiPurchase(user,id,po.poNo());
        return save(p,Status.CONFIRMED,po.poNo());
    }

    private Summary save(Summary p, Status status, String poNo) {
        if (jdbc.update("update ai_pending_actions set status=?,po_no=? where id=? and status='WAITING'",
                status.name(),poNo,p.actionId())!=1) throw new ConflictException("Proposal already decided");
        return new Summary(p.actionId(),p.draft(),status,p.expiresAt(),poNo);
    }
}
