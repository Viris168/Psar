package com.psar.notification.listener;

import com.psar.loyalty.event.PointsEarnedEvent;
import com.psar.notification.entity.NotificationType;
import com.psar.notification.service.NotificationService;
import com.psar.order.dto.response.OrderSummary;
import com.psar.order.service.OrderLookupService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

/**
 * A delivered order earned points → POINTS_EARNED to the customer, after the delivery committed, in a new
 * transaction: a failure is logged and never undoes the delivery or the points. In-process until Phase 9.
 */
@Slf4j
@Component
public class PointsNotificationListener {

    static final String LINK = "/account/points";

    private final OrderLookupService orderLookupService;
    private final NotificationService notificationService;
    private final TransactionTemplate requiresNew;

    public PointsNotificationListener(OrderLookupService orderLookupService, NotificationService notificationService,
                                      PlatformTransactionManager transactionManager) {
        this.orderLookupService = orderLookupService;
        this.notificationService = notificationService;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, condition = "!@notificationMode.enabled()")
    public void onPointsEarned(PointsEarnedEvent event) {
        if (event.points() <= 0) {
            return;
        }
        try {
            requiresNew.executeWithoutResult(status -> notify(null, event));
        } catch (RuntimeException ex) {
            log.error("Points notification failed for order {}", event.orderId(), ex);
        }
    }

    void notify(String key, PointsEarnedEvent event) {
        OrderSummary order = orderLookupService.summary(event.orderId());
        String points = event.points() == 1 ? "1 point" : event.points() + " points";
        notificationService.notifyUsersOnce(key, List.of(event.userId()), NotificationType.POINTS_EARNED,
                "You earned " + points,
                "Order %s earned you %s. Use them for rewards before they expire in a year.".formatted(
                        order.orderNo(), points),
                LINK);
    }
}
