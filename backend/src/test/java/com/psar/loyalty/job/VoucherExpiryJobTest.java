package com.psar.loyalty.job;

import com.psar.catalog.entity.Product;
import com.psar.loyalty.entity.RedemptionStatus;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class VoucherExpiryJobTest extends IntegrationTest {

    @Autowired
    private VoucherExpiryJob job;
    @Autowired
    private CatalogFixtures catalog;
    @Autowired
    private LoyaltyFixtures loyalty;
    @Autowired
    private OrderFixtures orders;

    @Test
    void voucherExpiryJob_availablePastExpiry_expired() {
        User customer = orders.customer();
        loyalty.givePoints(customer, 40);
        Reward reward = loyalty.discountReward(100, "5.00", null);
        RewardRedemption overdue = loyalty.voucher(customer, reward, clock.instant().minus(Duration.ofMinutes(5)));
        RewardRedemption fresh = loyalty.voucher(customer, reward);
        RewardRedemption used = loyalty.voucher(customer, reward, clock.instant().plus(Duration.ofMinutes(1)));
        Product product = catalog.product(catalog.category("Voucher expiry"), "Expiry item", "4.00", 5, 1);
        Order order = orders.order(customer, orders.cityAddress(customer), PaymentMethod.CASH_ON_DELIVERY,
                OrderStatus.CONFIRMED, Map.of(product, 1));
        loyalty.markUsed(used, order);
        clock.advance(Duration.ofMinutes(2)); // the used one is past its date too, but it was used in time

        assertThat(job.expireVouchers()).isGreaterThanOrEqualTo(1);

        assertThat(loyalty.reload(overdue).getStatus()).isEqualTo(RedemptionStatus.EXPIRED);
        assertThat(loyalty.reload(fresh).getStatus()).isEqualTo(RedemptionStatus.AVAILABLE);
        RewardRedemption stillUsed = loyalty.reload(used);
        assertThat(stillUsed.getStatus()).isEqualTo(RedemptionStatus.USED);
        assertThat(stillUsed.getUsedOrderId()).isEqualTo(order.getId());
        // points spent on vouchers are not given back
        assertThat(loyalty.balance(customer)).isEqualTo(40);

        // idempotent: nothing of ours left to expire
        job.expireVouchers();
        assertThat(loyalty.reload(overdue).getStatus()).isEqualTo(RedemptionStatus.EXPIRED);
        assertThat(loyalty.reload(fresh).getStatus()).isEqualTo(RedemptionStatus.AVAILABLE);
    }
}
