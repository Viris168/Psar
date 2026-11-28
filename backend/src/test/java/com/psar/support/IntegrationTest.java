package com.psar.support;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Base for integration tests: full app + real PostgreSQL (Testcontainers) + MockMvc.
 * All subclasses share one cached Spring context and one container, so don't add
 * per-class @MockitoBean / @TestPropertySource (each variation starts a new context).
 * <p>
 * Tests don't roll back: create your own data with unique emails, don't assume an empty table.
 * Exceptions, because they would change every later test's results: every promotion is deactivated after each
 * test (an automatic shop-wide one changes prices), the point rules are put back to the two seeded ones
 * (they decide every delivered order's points), and the two seeded subscription plans are put back (every other
 * plan is deactivated). Subscription periods stay: a customer you make a member is one for every later test.
 */
@SpringBootTest(properties = "app.scheduling.enabled=false")
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CatalogFixtures.class, SystemFixtures.class, OrderFixtures.class,
        PaymentFixtures.class, PromotionFixtures.class,
        LoyaltyFixtures.class, SubscriptionFixtures.class})
public abstract class IntegrationTest {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    /** The app's Clock: {@code clock.advance(...)} to move time; reset after every test. */
    @Autowired
    protected TestClock clock;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void resetClock() {
        clock.reset();
    }

    @AfterEach
    void deactivatePromotions() {
        jdbcTemplate.update("update promotions set is_active = false where is_active");
    }

    /** The V7 seed (PRD §3.9). Nothing references point_rules, so replacing the rows is safe. */
    @AfterEach
    void resetPointRules() {
        jdbcTemplate.update("delete from point_rules");
        jdbcTemplate.update("insert into point_rules (min_amount, points, member_points) "
                + "values (50.00, 1, 2), (100.00, 5, 5)");
    }

    /** The V8 seed (PRD §3.10, §7.2). Periods reference plans, so plans are reset in place, never deleted. */
    @AfterEach
    void resetSubscriptionPlans() {
        jdbcTemplate.update("update subscription_plans set is_active = false "
                + "where is_active and public_id not in (?, ?)", SubscriptionFixtures.MONTHLY, SubscriptionFixtures.YEARLY);
        jdbcTemplate.update("update subscription_plans set name = 'Monthly', duration_months = 1, price = 4.99, "
                + "free_city_delivery = true, is_active = true, description = 'Free city delivery, member points "
                + "and members-only promotions for 1 month' where public_id = ?", SubscriptionFixtures.MONTHLY);
        jdbcTemplate.update("update subscription_plans set name = 'Yearly', duration_months = 12, price = 49.99, "
                + "free_city_delivery = true, is_active = true, description = 'Free city delivery, member points "
                + "and members-only promotions for 12 months' where public_id = ?", SubscriptionFixtures.YEARLY);
    }

    protected String json(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
