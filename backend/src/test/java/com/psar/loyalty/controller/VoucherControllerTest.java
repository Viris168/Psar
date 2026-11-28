package com.psar.loyalty.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.catalog.entity.Product;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardRedemption;
import com.psar.order.entity.Order;
import com.psar.order.entity.OrderStatus;
import com.psar.order.entity.PaymentMethod;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.LoyaltyFixtures;
import com.psar.support.OrderFixtures;
import com.psar.support.SystemFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** GET /api/vouchers: only mine, status filter, used order shown by number. */
class VoucherControllerTest extends IntegrationTest {

    private static final String MINE = "/api/vouchers";

    @Autowired
    private CatalogFixtures catalog;
    @Autowired
    private LoyaltyFixtures loyalty;
    @Autowired
    private OrderFixtures orders;
    @Autowired
    private SystemFixtures system;

    @Test
    void myVouchers_othersNotVisible() throws Exception {
        User me = orders.customer();
        User other = orders.customer();
        Reward reward = loyalty.discountReward(100, "5.00", null);
        RewardRedemption mine = loyalty.voucher(me, reward);
        RewardRedemption theirs = loyalty.voucher(other, reward);

        JsonNode body = list(me, null);
        assertThat(codes(body)).containsExactly(mine.getVoucherCode()).doesNotContain(theirs.getVoucherCode());
        JsonNode voucher = body.get("content").get(0);
        assertThat(voucher.get("publicId").asText()).isEqualTo(mine.getPublicId().toString());
        assertThat(voucher.get("rewardName").asText()).isEqualTo(reward.getName());
        assertThat(voucher.has("id")).isFalse();
        assertThat(voucher.has("userId")).isFalse();

        mockMvc.perform(get(MINE).with(TestAuth.as(system.user(Role.STAFF)))).andExpect(status().isForbidden());
        mockMvc.perform(get(MINE)).andExpect(status().isUnauthorized());
    }

    @Test
    void myVouchers_statusFilter_usedShowsOrderNumber() throws Exception {
        User me = orders.customer();
        Product product = catalog.product(catalog.category("Voucher list"), "Free rambutan", "1.50", 10, 1);
        Reward free = loyalty.freeProductReward(60, product);
        Reward discount = loyalty.discountReward(100, "5.00", null);

        RewardRedemption available = loyalty.voucher(me, free);
        RewardRedemption pastDate = loyalty.voucher(me, discount, clock.instant().minus(Duration.ofHours(1)));
        RewardRedemption expired = loyalty.voucher(me, discount);
        loyalty.markExpired(expired);
        RewardRedemption used = loyalty.voucher(me, discount);
        Order order = orders.order(me, orders.cityAddress(me), PaymentMethod.CASH_ON_DELIVERY, OrderStatus.CONFIRMED,
                Map.of(product, 1));
        loyalty.markUsed(used, order);

        assertThat(codes(list(me, null))).containsExactly(used.getVoucherCode(), expired.getVoucherCode(),
                pastDate.getVoucherCode(), available.getVoucherCode());
        JsonNode usable = list(me, "AVAILABLE");
        assertThat(codes(usable)).containsExactly(available.getVoucherCode());
        JsonNode freeVoucher = usable.get("content").get(0);
        assertThat(freeVoucher.get("product").get("publicId").asText()).isEqualTo(product.getPublicId().toString());
        assertThat(freeVoucher.get("usedOrderNumber").isNull()).isTrue();

        // past its date = EXPIRED, even before the job ran
        JsonNode expiredList = list(me, "EXPIRED");
        assertThat(codes(expiredList)).containsExactly(expired.getVoucherCode(), pastDate.getVoucherCode());
        assertThat(expiredList.get("content").get(1).get("status").asText()).isEqualTo("EXPIRED");

        JsonNode usedList = list(me, "USED");
        assertThat(codes(usedList)).containsExactly(used.getVoucherCode());
        assertThat(usedList.get("content").get(0).get("usedOrderNumber").asText()).isEqualTo(order.getOrderNo());
        assertThat(usedList.get("content").get(0).get("usedOrderPublicId").asText())
                .isEqualTo(order.getPublicId().toString());
    }

    private JsonNode list(User user, String status) throws Exception {
        var request = get(MINE).with(TestAuth.as(user));
        if (status != null) {
            request = request.param("status", status);
        }
        return objectMapper.readTree(mockMvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    private static List<String> codes(JsonNode page) {
        List<String> codes = new ArrayList<>();
        page.get("content").forEach(v -> codes.add(v.get("code").asText()));
        return codes;
    }
}
