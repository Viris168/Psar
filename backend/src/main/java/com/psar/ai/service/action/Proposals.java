package com.psar.ai.service.action;

import com.psar.ai.service.tool.Actor;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface Proposals {
    enum Status { WAITING, CONFIRMED, REJECTED, EXPIRED }
    record Line(UUID productId, int quantity) {
        public Line {
            if (productId == null || quantity < 1 || quantity > 1_000_000) throw new IllegalArgumentException("Invalid quantity");
        }
    }
    record Draft(UUID supplierId, List<Line> items) {
        public Draft {
            items = List.copyOf(items);
            if (supplierId == null || items.isEmpty() || items.size() > 20 || items.stream().map(Line::productId).distinct().count() != items.size()) throw new IllegalArgumentException("Missing items");
        }
    }
    record Summary(UUID actionId, Draft draft, Status status, Instant expiresAt, String poNo) {}

    Summary propose(Actor.Turn turn, Draft draft);

    /** Private review endpoint only. Never register decisions as model tools. */
    interface Decisions {
        record Cost(UUID productId, BigDecimal unitCost) {}
        Summary confirm(Actor actor, UUID actionId, List<Cost> costs);
        Summary reject(Actor actor, UUID actionId);
    }
}
