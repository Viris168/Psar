package com.psar.loyalty.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.catalog.entity.Product;
import com.psar.loyalty.entity.PointTransaction;
import com.psar.loyalty.entity.PointTransactionType;
import com.psar.loyalty.entity.Reward;
import com.psar.loyalty.entity.RewardType;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Public rewards catalog and POST /api/rewards/{publicId}/redeem: points, stock, voucher, races. */
class RewardControllerTest extends IntegrationTest {

    private static final String PUBLIC = "/api/public/rewards";

    @Autowired
    private CatalogFixtures catalog;
    @Autowired
    private LoyaltyFixtures loyalty;
    @Autowired
    private OrderFixtures orders;
    @Autowired
    private SystemFixtures system;
    @Autowired
    private JdbcTemplate jdbc;

    // ---- catalog -------------------------------------------------------------------------------

    @Test
    void publicRewards_inactiveHidden() throws Exception {
        Product product = catalog.product(catalog.category("Reward catalog"), "Free durian", "6.00", 5, 1);
        Reward active = loyalty.freeProductReward(70, product);
        Reward soldOut = loyalty.discountReward(90, "3.00", 0);
        Reward inactive = loyalty.reward(RewardType.FREE_DELIVERY, 60,
                r -> r.setActive(false));

        List<JsonNode> all = allPublicRewards();
        Set<String> ids = new HashSet<>();
        all.forEach(r -> ids.add(r.get("publicId").asText()));
        assertThat(ids).contains(active.getPublicId().toString(), soldOut.getPublicId().toString())
                .doesNotContain(inactive.getPublicId().toString());

        JsonNode free = find(all, active);
        assertThat(free.get("product").get("slug").asText()).isEqualTo(product.getSlug());
        assertThat(free.get("inStock").asBoolean()).isTrue();
        assertThat(free.has("id")).isFalse();
        assertThat(free.get("product").has("id")).isFalse();
        JsonNode out = find(all, soldOut);
        assertThat(out.get("inStock").asBoolean()).isFalse();
        assertThat(out.get("stock").asInt()).isZero();

        // cheapest first
        List<Integer> costs = all.stream().map(r -> r.get("pointsCost").asInt()).toList();
        assertThat(costs).isSorted();
    }

    // ---- redeem --------------------------------------------------------------------------------

    @Test
    void redeem_enoughPoints_voucherAndBalanceDown() throws Exception {
        User customer = orders.customer();
        loyalty.givePoints(customer, 250);
        Reward reward = loyalty.reward(RewardType.DISCOUNT_VOUCHER, 100, r -> {
            r.setDiscountAmount(new BigDecimal("5.00"));
            r.setStock(4);
            r.setVoucherValidDays(10);
        });
        Instant before = clock.instant();

        JsonNode body = read(redeem(customer, reward).andExpect(status().isCreated()));
        Instant after = clock.instant();
        JsonNode voucher = body.get("voucher");
        assertThat(body.get("pointsBalance").asInt()).isEqualTo(150);
        assertThat(voucher.get("code").asText()).matches("PSAR-[A-Z0-9]{8}");
        assertThat(voucher.get("status").asText()).isEqualTo("AVAILABLE");
        assertThat(voucher.get("rewardName").asText()).isEqualTo(reward.getName());
        assertThat(voucher.get("rewardType").asText()).isEqualTo("DISCOUNT_VOUCHER");
        assertThat(voucher.get("discountAmount").decimalValue()).isEqualByComparingTo("5.00");
        assertThat(voucher.get("pointsUsed").asInt()).isEqualTo(100);
        assertThat(Instant.parse(voucher.get("expiresAt").asText()))
                .isBetween(before.plus(Duration.ofDays(10)), after.plus(Duration.ofDays(10)));

        assertThat(loyalty.balance(customer)).isEqualTo(150);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(150);
        PointTransaction redeemRow = loyalty.transactions(customer).get(0);
        assertThat(redeemRow.getType()).isEqualTo(PointTransactionType.REDEEM);
        assertThat(redeemRow.getPoints()).isEqualTo(-100);
        assertThat(redeemRow.getRedemptionId()).isNotNull();
        assertThat(loyalty.reload(reward).getStock()).isEqualTo(3);
        assertThat(jdbc.queryForObject("select voucher_code from reward_redemptions where id = ?", String.class,
                redeemRow.getRedemptionId())).isEqualTo(voucher.get("code").asText());
    }

    @Test
    void redeem_notEnoughPoints_409NothingChanged() throws Exception {
        User customer = orders.customer();
        loyalty.givePoints(customer, 99);
        Reward reward = loyalty.discountReward(100, "5.00", 5);

        redeem(customer, reward).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INSUFFICIENT_POINTS"));

        assertThat(loyalty.balance(customer)).isEqualTo(99);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(99);
        assertThat(loyalty.transactions(customer)).hasSize(1);
        assertThat(loyalty.reload(reward).getStock()).isEqualTo(5);
        assertThat(redemptionsOf(customer)).isZero();
    }

    @Test
    void redeem_outOfStock_409NothingChanged() throws Exception {
        User customer = orders.customer();
        loyalty.givePoints(customer, 500);
        Reward reward = loyalty.discountReward(100, "5.00", 0);

        redeem(customer, reward).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REWARD_OUT_OF_STOCK"));

        assertThat(loyalty.balance(customer)).isEqualTo(500);
        assertThat(redemptionsOf(customer)).isZero();
    }

    @Test
    void redeem_inactiveOrUnknown_404() throws Exception {
        User customer = orders.customer();
        loyalty.givePoints(customer, 500);
        Reward inactive = loyalty.reward(RewardType.FREE_DELIVERY, 50,
                r -> r.setActive(false));

        redeem(customer, inactive).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/rewards/" + UUID.randomUUID() + "/redeem").with(TestAuth.as(customer)))
                .andExpect(status().isNotFound());
        assertThat(loyalty.balance(customer)).isEqualTo(500);
    }

    @Test
    void redeem_notCustomer_403or401() throws Exception {
        Reward reward = loyalty.freeDeliveryReward(50);
        User staff = system.user(Role.STAFF);
        mockMvc.perform(post("/api/rewards/" + reward.getPublicId() + "/redeem").with(TestAuth.as(staff)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/rewards/" + reward.getPublicId() + "/redeem"))
                .andExpect(status().isUnauthorized());
    }

    /** 10 customers with enough points, 3 left → exactly 3 vouchers; the rest 409, their points untouched. */
    @Test
    void redeem_stockThree_tenCustomersConcurrently_exactlyThree() throws Exception {
        Reward reward = loyalty.discountReward(50, "2.00", 3);
        List<User> customers = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            User customer = orders.customer();
            loyalty.givePoints(customer, 100);
            customers.add(customer);
        }

        List<MvcResult> results = concurrently(customers.stream()
                .<Callable<MvcResult>>map(c -> () -> redeem(c, reward).andReturn()).toList());

        assertThat(statuses(results)).filteredOn(s -> s == 201).hasSize(3);
        assertThat(statuses(results)).filteredOn(s -> s == 409).hasSize(7);
        assertThat(codes(results)).containsOnly("REWARD_OUT_OF_STOCK");
        assertThat(loyalty.reload(reward).getStock()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from reward_redemptions where reward_id = ?", Long.class,
                reward.getId())).isEqualTo(3);
        assertThat(customers).extracting(loyalty::balance).filteredOn(b -> b == 50).hasSize(3);
        assertThat(customers).extracting(loyalty::balance).filteredOn(b -> b == 100).hasSize(7);
        for (User customer : customers) {
            assertThat(loyalty.ledgerSum(customer)).isEqualTo(loyalty.balance(customer));
        }
    }

    /** One customer with points for 3, 10 redeems at once → exactly 3; the balance never goes below 0. */
    @Test
    void redeem_balanceForThree_tenConcurrentRedeems_exactlyThree() throws Exception {
        Reward reward = loyalty.discountReward(50, "2.00", null);
        User customer = orders.customer();
        loyalty.givePoints(customer, 160);

        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            tasks.add(() -> redeem(customer, reward).andReturn());
        }
        List<MvcResult> results = concurrently(tasks);

        assertThat(statuses(results)).filteredOn(s -> s == 201).hasSize(3);
        assertThat(statuses(results)).filteredOn(s -> s == 409).hasSize(7);
        assertThat(codes(results)).containsOnly("INSUFFICIENT_POINTS");
        assertThat(loyalty.balance(customer)).isEqualTo(10);
        assertThat(loyalty.ledgerSum(customer)).isEqualTo(10);
        assertThat(redemptionsOf(customer)).isEqualTo(3);
        assertThat(loyalty.reload(reward).getStock()).isNull();
        Set<String> codes = new HashSet<>(jdbc.queryForList(
                "select voucher_code from reward_redemptions where user_id = ?", String.class, customer.getId()));
        assertThat(codes).hasSize(3);
    }

    // ---- helpers -------------------------------------------------------------------------------

    private ResultActions redeem(User customer, Reward reward) throws Exception {
        return mockMvc.perform(post("/api/rewards/" + reward.getPublicId() + "/redeem").with(TestAuth.as(customer)));
    }

    private List<MvcResult> concurrently(List<Callable<MvcResult>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (Callable<MvcResult> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<Integer> statuses(List<MvcResult> results) {
        return results.stream().map(r -> r.getResponse().getStatus()).toList();
    }

    private List<String> codes(List<MvcResult> results) throws Exception {
        List<String> codes = new ArrayList<>();
        for (MvcResult result : results) {
            if (result.getResponse().getStatus() != 201) {
                codes.add(objectMapper.readTree(result.getResponse().getContentAsString()).get("code").asText());
            }
        }
        return codes;
    }

    private long redemptionsOf(User customer) {
        return jdbc.queryForObject("select count(*) from reward_redemptions where user_id = ?", Long.class,
                customer.getId());
    }

    private List<JsonNode> allPublicRewards() throws Exception {
        List<JsonNode> all = new ArrayList<>();
        int page = 0;
        JsonNode body;
        do {
            body = read(mockMvc.perform(get(PUBLIC).param("page", String.valueOf(page)).param("size", "100"))
                    .andExpect(status().isOk()));
            body.get("content").forEach(all::add);
            page++;
        } while (page < body.get("totalPages").asInt());
        return all;
    }

    private static JsonNode find(List<JsonNode> rewards, Reward reward) {
        return rewards.stream().filter(r -> r.get("publicId").asText().equals(reward.getPublicId().toString()))
                .findFirst().orElseThrow();
    }

    private JsonNode read(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
