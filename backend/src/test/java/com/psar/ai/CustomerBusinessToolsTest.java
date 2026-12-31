package com.psar.ai;

import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.StoreTools;
import com.psar.catalog.service.ProductService;
import com.psar.common.exception.NotFoundException;
import com.psar.inventory.entity.MovementReason;
import com.psar.inventory.service.StockService;
import com.psar.loyalty.service.PointsService;
import com.psar.order.dto.request.ReportRange;
import com.psar.order.service.orders.OrderService;
import com.psar.promotion.service.PublicPromotionService;
import com.psar.subscription.service.MySubscriptionService;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.PromotionFixtures;
import com.psar.support.SystemFixtures;
import com.psar.user.entity.Role;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static com.psar.promotion.entity.PromotionScope.ORDER;
import static com.psar.promotion.entity.PromotionType.FREE_DELIVERY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(AiFixtures.class)
@Transactional
class CustomerBusinessToolsTest extends IntegrationTest {
    private static final PageRequest FIRST = PageRequest.of(0, 5);

    @Autowired StoreTools tools;
    @Autowired Actor.Resolver actors;
    @Autowired AiFixtures fixtures;
    @Autowired SystemFixtures users;
    @Autowired CatalogFixtures catalog;
    @Autowired PromotionFixtures offers;
    @Autowired ProductService products;
    @Autowired StockService stock;
    @Autowired PublicPromotionService promotions;
    @Autowired OrderService orders;
    @Autowired PointsService points;
    @Autowired MySubscriptionService subscriptions;
    @Autowired EntityManager entities;

    @Test
    void search_moreThanFiveMatches_returnsFirstFiveByStorefrontName() {
        var actor = actors.requireActive(users.user(Role.CUSTOMER).getId());
        var grains = catalog.category("Grains");
        for (int i = 6; i > 0; i--) {
            catalog.product(grains, "Rice " + i, "3.50", 8, 1);
        }
        entities.flush();
        entities.clear();

        var filter = new ProductService.PublicFilter(grains.getSlug(), "rice", null, null, null, "NAME");
        var rows = products.searchPublic(filter, 0, 5).content();
        assertThat(rows).extracting(p -> p.name())
                .containsExactly("Rice 1", "Rice 2", "Rice 3", "Rice 4", "Rice 5");
        var result = answer(actor, "find products rice category=" + grains.getSlug(), "en");
        assertThat(result.lines().skip(1).toList()).containsExactlyElementsOf(rows.stream()
                .map(p -> p.name() + " — $3.50 / pcs — in stock").toList());
    }

    @Test
    void search_publicProductsOnly_tracksStorefrontFiltersAndStockChanges() {
        var actor = actors.requireActive(users.user(Role.CUSTOMER).getId());
        var grains = catalog.category("Grains");
        var rice = catalog.product(grains, "Sticky Rice", "4.20", 17, 1);
        entities.refresh(rice); // Initial stock is a bulk update in the fixture.
        rice.setNameKh("អង្ករដំណើប");
        catalog.product(grains, "Rice at limit", "10.00", 2, 1);
        catalog.product(grains, "Rice sold out", "1.00", 0, 1);
        catalog.product(grains, "Rice hidden", "3.00", 1, 1).setActive(false);
        entities.flush();
        entities.clear();

        var filter = new ProductService.PublicFilter(grains.getSlug(), "rice", null,
                new BigDecimal("9.99"), true, "NAME");
        var page = products.searchPublic(filter, 0, 5).content();
        assertThat(page).extracting(p -> p.publicId()).containsExactly(rice.getPublicId());
        var card = page.getFirst();
        String query = "find rice in stock under $10 category=" + grains.getSlug();
        assertThat(answer(actor, query, "en")).isEqualTo("Catalog results\n%s — $%s / %s — in stock",
                card.name(), card.sellPrice(), card.unit());
        assertThat(answer(actor, "ស្វែងរកទំនិញ អង្ករ category=" + grains.getSlug(), "km"))
                .isEqualTo("លទ្ធផលស្វែងរក\n%s — $%s / %s — មានស្តុក", card.nameKh(), card.sellPrice(), card.unit());
        stock.adjust(rice.getPublicId(), -17, MovementReason.CORRECTION, "synthetic", catalog.manager().getId());
        entities.flush();
        entities.clear();
        assertThat(products.getPublic(rice.getSlug()).inStock()).isFalse();
        assertThat(answer(actor, query, "en")).isEqualTo("No matching products found.");
        assertThat(answer(actor, "search products " + rice.getSku(), "en"))
                .isEqualTo("Catalog results\nSticky Rice — $4.20 / pcs — out of stock");
        assertThat(answer(actor, "search products " + UUID.randomUUID(), "en"))
                .isEqualTo("No matching products found.");
    }

    @Test
    void promotions_runningOffersOnly_matchPublicPageAndExpire() {
        var actor = actors.requireActive(users.user(Role.CUSTOMER).getId());
        var regular = offers.freeDelivery(null);
        var member = offers.save(FREE_DELIVERY, ORDER, p -> p.setMembersOnly(true));
        offers.save(FREE_DELIVERY, ORDER, p -> p.setActive(false));
        offers.save(FREE_DELIVERY, ORDER, p -> p.setStartDate(clock.instant().plus(Duration.ofDays(2))));
        offers.coupon(offers.uniqueCode("PRIVATE"), "1.00", null, null, null);

        var rows = promotions.listRunning(FIRST).content();
        assertThat(rows).extracting(p -> p.name()).containsExactly(regular.getName(), member.getName());
        var firstEnd = rows.getFirst().endsAt().atZone(ReportRange.SHOP).toLocalDate();
        var lastEnd = rows.getLast().endsAt().atZone(ReportRange.SHOP).toLocalDate();
        assertThat(answer(actor, "promotions", "en")).isEqualTo("%s until %s\n%s (members only) until %s",
                regular.getName(), firstEnd, member.getName(), lastEnd);
        assertThat(answer(actor, "ការផ្តល់ជូន", "km")).isEqualTo("%s ដល់ %s\n%s (សមាជិក) ដល់ %s",
                regular.getName(), firstEnd, member.getName(), lastEnd);
        clock.advance(Duration.ofDays(31));
        assertThat(answer(actor, "promotions", "en")).isEqualTo("No matching results.");
    }

    @Test
    void accounts_twoCustomers_isolateBalancesAndMembershipThroughExpiry() {
        var data = fixtures.seed();
        entities.clear();
        var member = actors.requireActive(data.member().getId());
        var other = actors.requireActive(data.other().getId());
        var a = points.myPoints(member.userId());
        var b = points.myPoints(other.userId());
        assertThat(a.balance()).isEqualTo(80);
        assertThat(b.balance()).isEqualTo(10);
        assertThat(answer(member, "ពិន្ទុរបស់ខ្ញុំ", "km")).isEqualTo("ពិន្ទុរបស់អ្នក " + a.balance());
        assertThat(answer(other, "my points", "en")).isEqualTo("Your points balance is " + b.balance());
        var current = subscriptions.me(member.userId());
        assertThat(current.member()).isTrue();
        assertThat(answer(member, "my membership", "en")).isEqualTo("Active membership · " + current.planName());
        assertThat(subscriptions.me(other.userId()).member()).isFalse();
        assertThat(answer(other, "សមាជិកភាពរបស់ខ្ញុំ", "km")).isEqualTo("គ្មានសមាជិកភាពសកម្មទេ។");
        clock.advance(Duration.ofDays(32));
        assertThat(answer(member, "my membership", "en")).isEqualTo("No active membership.");
    }

    @Test
    void orders_twoCustomers_onlyOwnerCanReadOrderDetails() {
        var data = fixtures.seed();
        entities.clear();
        var member = actors.requireActive(data.member().getId());
        var other = actors.requireActive(data.other().getId());
        var mine = orders.listMine(member.userId(), null, FIRST).content();
        assertThat(mine).hasSize(5);
        assertThat(answer(member, "my orders", "en").lines().toList())
                .containsExactlyElementsOf(mine.stream().map(o -> o.orderNo() + " — " + o.status()).toList());
        var detail = orders.getMine(other.userId(), data.otherOrder());
        assertThat(answer(other, "order status " + detail.publicId(), "en"))
                .isEqualTo(detail.orderNo() + " — " + detail.status());
        assertThat(answer(other, "ស្ថានភាពបញ្ជាទិញ " + detail.publicId(), "km"))
                .isEqualTo("ការបញ្ជាទិញលេខ " + detail.orderNo() + " បានបញ្ជាក់។");
        assertThatThrownBy(() -> answer(member, "order " + detail.publicId(), "en"))
                .isInstanceOf(NotFoundException.class).hasMessage("Order not found");
        assertThatThrownBy(() -> tools.ownedOrder(other, mine.getFirst().publicId()))
                .isInstanceOf(NotFoundException.class).hasMessage("Order not found");
        assertThatThrownBy(() -> answer(member, "order " + UUID.randomUUID(), "en"))
                .isInstanceOf(NotFoundException.class).hasMessage("Order not found");
    }

    private String answer(Actor actor, String prompt, String locale) {
        return tools.answer(actor, StoreTools.parse(prompt), locale);
    }
}
