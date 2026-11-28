package com.psar.notification.listener;

import com.psar.notification.entity.Notification;
import com.psar.notification.entity.NotificationType;
import com.psar.promotion.entity.Promotion;
import com.psar.promotion.entity.PromotionScope;
import com.psar.promotion.entity.PromotionType;
import com.psar.support.IntegrationTest;
import com.psar.support.PromotionFixtures;
import com.psar.support.SubscriptionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.support.TestAuth;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A members-only promotion's broadcast reaches only customers who are members when it is sent
 * (task/task8.md "Benefit rules"). Only this test's own customers are checked: other tests leave members behind.
 */
class PromotionMembersBroadcastTest extends IntegrationTest {

    @Autowired
    private SystemFixtures system;
    @Autowired
    private PromotionFixtures promotions;
    @Autowired
    private SubscriptionFixtures subscriptions;

    @Test
    void broadcast_membersOnly_onlyMembersNotified() throws Exception {
        User member = system.user(Role.CUSTOMER);
        subscriptions.member(member);
        User yearlyMember = system.user(Role.CUSTOMER);
        subscriptions.member(yearlyMember, subscriptions.yearly());
        User notMember = system.user(Role.CUSTOMER);
        User formerMember = system.user(Role.CUSTOMER);
        subscriptions.member(formerMember, subscriptions.monthly(), clock.instant().minus(Duration.ofDays(40)),
                clock.instant().minus(Duration.ofDays(10)));
        User futureMember = system.user(Role.CUSTOMER);
        subscriptions.member(futureMember, subscriptions.monthly(), clock.instant().plus(Duration.ofDays(1)),
                clock.instant().plus(Duration.ofDays(31)));
        User inactiveMember = system.user(Role.CUSTOMER, false);
        subscriptions.member(inactiveMember);
        String code = promotions.uniqueCode("MBC");
        Promotion promotion = promotions.save(PromotionType.FIXED_AMOUNT, PromotionScope.ORDER, p -> {
            p.setCouponCode(code);
            p.setDiscountValue(new BigDecimal("3.00"));
            p.setMembersOnly(true);
        });

        mockMvc.perform(post("/api/admin/promotions/" + promotion.getPublicId() + "/broadcast")
                        .with(TestAuth.as(system.user(Role.MANAGER))))
                .andExpect(status().isOk());

        assertThat(notes(member, promotion)).hasSize(1);
        assertThat(notes(member, promotion).getFirst().getMessage()).contains("$3.00 off", code, "For members only.");
        assertThat(notes(yearlyMember, promotion)).hasSize(1);
        assertThat(notes(notMember, promotion)).isEmpty();
        assertThat(notes(formerMember, promotion)).isEmpty();
        assertThat(notes(futureMember, promotion)).isEmpty();
        assertThat(notes(inactiveMember, promotion)).isEmpty();
    }

    @Test
    void broadcast_everyone_membersAndNonMembersNotified() throws Exception {
        User member = system.user(Role.CUSTOMER);
        subscriptions.member(member);
        User notMember = system.user(Role.CUSTOMER);
        Promotion promotion = promotions.coupon(promotions.uniqueCode("EBC"), "2.00", null, null, null);

        mockMvc.perform(post("/api/admin/promotions/" + promotion.getPublicId() + "/broadcast")
                        .with(TestAuth.as(system.user(Role.MANAGER))))
                .andExpect(status().isOk());

        assertThat(notes(member, promotion)).hasSize(1);
        assertThat(notes(notMember, promotion)).hasSize(1);
        assertThat(notes(notMember, promotion).getFirst().getMessage()).doesNotContain("members only");
    }

    private List<Notification> notes(User user, Promotion promotion) {
        return system.notifications(user, NotificationType.PROMOTION).stream()
                .filter(n -> n.getTitle().equals(promotion.getName()))
                .toList();
    }
}
