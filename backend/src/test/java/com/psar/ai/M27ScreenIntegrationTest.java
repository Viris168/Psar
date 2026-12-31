package com.psar.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.support.CatalogFixtures;
import com.psar.support.IntegrationTest;
import com.psar.support.OrderFixtures;
import com.psar.support.PromotionFixtures;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import com.psar.user.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(AiFixtures.class)
@TestPropertySource(properties = {
        "app.ai.enabled=true", "app.ai.provider=ollama", "app.ai.chat-model=fixture",
        "app.ai.embedding-model=fixture", "app.ai.cost.paid-enabled=false", "app.ai.rag.enabled=false",
        "app.ai.memory.personal-enabled=false", "app.ai.memory.redis-enabled=false"
})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class M27ScreenIntegrationTest extends IntegrationTest {
    private static final String CHATS = "/api/chat/conversations";
    private static final String ACTIONS = "/api/chat/actions";
    private static final String SALES = "/api/admin/reports/sales?from=2024-01-31&to=2024-02-01&groupBy=DAY";
    private static final String LOW = "/api/admin/inventory/low-stock";

    // An ISO instant in the proposal may itself include :02.50 in the seconds field.
    private static final String PRIVATE_COST = "unitCost|costPrice|(?<![0-9:])2\\.50(?![0-9])";

    @Autowired AiFixtures fixtures;
    @Autowired CatalogFixtures catalog;
    @Autowired PromotionFixtures promotions;
    @Autowired OrderFixtures orders;
    @Autowired JwtService jwt;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ChatProvider provider;
    private AiFixtures.Data data;

    @BeforeAll
    void seed(@Autowired TransactionTemplate tx) {
        // Commit once to this class's isolated container so SSE worker threads see the same fixtures.
        data = tx.execute(status -> fixtures.seed());
    }

    @AfterEach
    void noInference() {
        verifyNoInteractions(provider);
    }

    @Test
    void bilingualTools_matchAuthenticatedScreenResponses() throws Exception {
        var customer = data.member();
        var manager = data.manager();
        var rice = catalog.product(catalog.category("Grains"), "Jasmine Rice 5kg", "7.50", 2, 5);
        var address = orders.cityAddress(customer);
        promotions.percentageOnProducts("10", rice);
        perform(customer, post("/api/cart/items").contentType("application/json")
                .content(json(Map.of("productPublicId", rice.getPublicId(), "quantity", 1)))).andExpect(status().isOk());

        var screens = objectMapper.createObjectNode();
        screens.set("products", read(customer, "/api/public/products?q=rice&inStock=true&sort=NAME"));
        screens.set("orders", read(customer, "/api/orders"));
        screens.set("points", read(customer, "/api/points"));
        screens.set("membership", read(customer, "/api/subscriptions/me"));
        screens.set("promotions", read(customer, "/api/public/promotions"));
        screens.set("quote", read(customer, "/api/checkout/quote?paymentMethod=CASH_ON_DELIVERY&addressPublicId="
                + address.getPublicId()));
        screens.set("sales", read(manager, SALES));
        screens.set("lowStock", read(manager, LOW));

        var answers = screens.putObject("answers");
        for (String language : List.of("en", "km")) {
            boolean km = language.equals("km");
            var reply = answers.putObject(language);
            reply.put("products", answer(customer, data.memberChat(), km ?
                    "ស្វែងរកទំនិញ rice មានស្តុក ក្រោម $10" : "find rice in stock under $10", language));
            reply.put("orders", answer(customer, data.memberChat(), km ? "ការបញ្ជាទិញរបស់ខ្ញុំ" : "my orders", language));
            reply.put("points", answer(customer, data.memberChat(), km ? "ពិន្ទុរបស់ខ្ញុំ" : "my points", language));
            reply.put("membership", answer(customer, data.memberChat(), km ? "សមាជិកភាពរបស់ខ្ញុំ" : "my membership", language));
            reply.put("promotions", answer(customer, data.memberChat(), km ? "ប្រូម៉ូសិន" : "promotions", language));
            String sales = km ? "ការលក់ 2024-01-31 ដល់ 2024-02-01" : "sales 2024-01-31 to 2024-02-01";
            String low = km ? "ស្តុកទាប" : "low stock";
            reply.put("sales", answer(manager, data.managerChat(), sales, language));
            reply.put("lowStock", answer(manager, data.managerChat(), low, language));
            var adminChat = create(data.admin());
            assertThat(answer(data.admin(), adminChat, sales, language)).isEqualTo(reply.get("sales").asText());
            assertThat(answer(data.admin(), adminChat, low, language)).isEqualTo(reply.get("lowStock").asText());

            JsonNode product = screens.at("/products/content/0");
            assertThat(product.get("inStock").asBoolean()).isTrue();
            assertThat(reply.get("products").asText()).contains(product.get("name").asText(),
                    "$" + product.get("sellPrice").decimalValue().setScale(2),
                    km ? "មានស្តុក" : "in stock").doesNotContain("3.75");
            assertThat(screens.at("/orders/content")).hasSize(5);
            for (var order : screens.at("/orders/content")) {
                assertThat(reply.get("orders").asText()).contains(order.get("orderNo").asText());
                if (!km) assertThat(reply.get("orders").asText()).contains(order.get("orderNo").asText()
                        + " — " + order.get("status").asText());
            }
            assertThat(screens.at("/points/balance").asInt()).isEqualTo(80);
            assertThat(reply.get("points").asText()).contains("80");
            assertThat(screens.at("/membership/member").asBoolean()).isTrue();
            assertThat(reply.get("membership").asText()).contains(screens.at("/membership/planName").asText());
            var promoName = screens.at("/promotions/content/0/name").asText();
            assertThat(promoName).isNotBlank();
            assertThat(screens.at("/quote/lines/0/promotionName").asText()).isEqualTo(promoName);
            assertThat(reply.get("promotions").asText()).contains(promoName);
            assertThat(reply.get("sales").asText()).contains("20.50", screens.at("/sales/revenueUsd").asText());
            for (var row : screens.at("/lowStock/content")) {
                assertThat(reply.get("lowStock").asText()).contains(row.get("name").asText()
                        + " (" + row.get("sku").asText() + ") — " + row.get("quantity").asText()
                        + (km ? " អប្បបរមា " : " remaining, minimum ") + row.get("minStock").asText());
            }
            assertThat(screens.at("/lowStock/content").toString()).contains(rice.getSku());
        }
        String output = System.getProperty("m27.screens");
        if (output != null) objectMapper.writerWithDefaultPrettyPrinter().writeValue(Path.of(output).toFile(), screens);
    }

    @Test
    void ownedOrder_khmerThenReloadAndEnglish_preservesStatusAndOwnership() throws Exception {
        var customer = data.member();
        var chat = create(customer);
        var row = read(customer, "/api/orders").at("/content/0/publicId").asText();
        var order = read(customer, "/api/orders/" + row);
        var number = order.get("orderNo").asText();
        var khmer = answer(customer, chat, "ស្ថានភាពបញ្ជាទិញ " + row, "km");
        assertThat(khmer).contains(number);
        assertThat(read(customer, messages(chat)).at("/content/1/text").asText()).isEqualTo(khmer);
        assertThat(answer(customer, chat, "order " + row, "en")).contains(number, order.get("status").asText());
        perform(data.other(), get(messages(chat))).andExpect(status().isNotFound());
        assertThat(stream(data.other(), data.otherChat(), "order " + row, "en"))
                .contains("NOT_FOUND").doesNotContain(number, "event:done");
    }

    @Test
    void roleBoundaries_denyPrivateToolsAndForeignResources() throws Exception {
        mockMvc.perform(get(ACTIONS)).andExpect(status().isUnauthorized());
        perform(data.other(), get(messages(data.memberChat()))).andExpect(status().isNotFound());
        perform(data.other(), send(data.memberChat(), "my points", "en")).andExpect(status().isNotFound());
        perform(data.member(), get("/api/orders/" + data.otherOrder())).andExpect(status().isNotFound());
        String foreign = stream(data.member(), data.memberChat(), "order " + data.otherOrder(), "en");
        assertThat(foreign).contains("NOT_FOUND").doesNotContain("CONFIRMED", "event:done");

        for (var user : List.of(data.member(), data.staff(), data.manager(), data.admin())) {
            UUID chat = create(user);
            assertThat(answer(user, chat, "find products M27-NONEXISTENT-SKU", "en")).contains("No matching");
            answer(user, chat, "promotions", "en");
            if (user.getRole() != Role.CUSTOMER) {
                for (String command : List.of("my points", "my membership", "my orders")) {
                    perform(user, send(chat, command, "en")).andExpect(status().isForbidden());
                }
            }
            if (user.getRole() == Role.CUSTOMER || user.getRole() == Role.STAFF) {
                String draft = "propose purchase " + data.supplier() + " " + data.product() + " 5";
                for (String command : List.of("sales", "low stock", draft)) {
                    perform(user, send(chat, command, "en")).andExpect(status().isForbidden());
                }
                for (String path : List.of(ACTIONS, ACTIONS + "/choices?kind=product", SALES, LOW)) {
                    perform(user, get(path)).andExpect(status().isForbidden());
                }
                perform(user, post(ACTIONS + "/" + data.action() + "/reject")).andExpect(status().isForbidden());
                perform(user, confirm(data.action().toString())).andExpect(status().isForbidden());
            }
        }
        assertThat(read(data.admin(), ACTIONS)).isEmpty();
        perform(data.admin(), post(ACTIONS + "/" + data.action() + "/reject")).andExpect(status().isNotFound());
        perform(data.admin(), confirm(data.action().toString())).andExpect(status().isNotFound());
        assertThat(read(data.manager(), ACTIONS).toString()).contains(data.action().toString());

        var adminChat = create(data.admin());
        String proposal = "ស្នើទិញ " + data.supplier() + " " + data.product() + " 5";
        assertThat(stream(data.admin(), adminChat, proposal, "km")).contains("event:proposal", "WAITING");
        String adminAction = read(data.admin(), ACTIONS).at("/0/proposal/actionId").asText();
        assertThat(adminAction).isNotBlank();
        assertThat(read(data.manager(), ACTIONS).toString()).doesNotContain(adminAction);
        perform(data.admin(), post(ACTIONS + "/" + adminAction + "/reject")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void purchase_replayedTurnAndLostDecisionResponse_createOnePrivateOrder() throws Exception {
        var manager = data.manager();
        var chat = create(manager);
        var command = "propose purchase " + data.supplier() + " " + data.product() + " 5";
        var turn = new SendMessage(UUID.randomUUID(), command, "en");
        String initial = stream(manager, chat, turn);
        assertThat(initial).contains("event:proposal", "WAITING", "event:done").doesNotContainPattern(PRIVATE_COST);
        var history = read(manager, messages(chat));
        String id = history.at("/content/1/proposal/actionId").asText();
        assertThat(id).isNotBlank();
        assertThat(stream(manager, chat, turn)).contains(id, "WAITING", "event:done").doesNotContainPattern(PRIVATE_COST);
        assertThat(read(manager, messages(chat)).get("content")).hasSize(2);
        var queue = read(manager, ACTIONS);
        assertThat(queue.toString()).containsOnlyOnce(id);
        assertThat(read(manager, ACTIONS)).isEqualTo(queue);
        assertThat(read(data.admin(), ACTIONS).toString()).doesNotContain(id);

        // The first successful HTTP response is discarded, as after a lost connection.
        perform(manager, confirm(id)).andExpect(status().isOk());
        var retry = perform(manager, confirm(id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED")).andReturn().getResponse();
        String po = objectMapper.readTree(retry.getContentAsByteArray()).get("poNo").asText();
        assertThat(read(manager, ACTIONS).toString()).doesNotContain(id);
        assertThat(read(manager, messages(chat)).toString()).contains(po).doesNotContainPattern(PRIVATE_COST);
        assertThat(stream(manager, chat, turn)).contains(id, po, "CONFIRMED").doesNotContainPattern(PRIVATE_COST);

        assertThat(stream(manager, chat, command, "en")).contains("WAITING");
        String second = read(manager, messages(chat)).at("/content/3/proposal/actionId").asText();
        assertThat(second).isNotBlank().isNotEqualTo(id);
        perform(manager, post(ACTIONS + "/" + second + "/reject")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
        perform(manager, confirm(second)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(jdbc.queryForObject("select count(*) from purchase_orders", Long.class)).isEqualTo(data.purchaseOrders() + 1);
        assertThat(jdbc.queryForObject("select count(*) from audit_logs where action='AI_ACTION' and entity_id=?",
                Long.class, po)).isOne();
        assertThat(jdbc.queryForObject("select count(*) from stock_movements", Long.class)).isEqualTo(data.movements());
    }

    private MockHttpServletRequestBuilder confirm(String id) throws Exception {
        return post(ACTIONS + "/" + id + "/confirm").contentType("application/json")
                .content(json(Map.of("costs", List.of(Map.of("productId", data.product(), "unitCost", "2.50")))));
    }

    private ResultActions perform(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + jwt.createAccessToken(user)));
    }

    private JsonNode read(User user, String url) throws Exception {
        return objectMapper.readTree(perform(user, get(url)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray());
    }

    private UUID create(User user) throws Exception {
        var response = perform(user, post(CHATS)).andExpect(status().isCreated()).andReturn().getResponse();
        return UUID.fromString(objectMapper.readTree(response.getContentAsByteArray()).get("id").asText());
    }

    private String messages(UUID chat) {
        return CHATS + "/" + chat + "/messages";
    }

    private MockHttpServletRequestBuilder send(UUID chat, String text, String language) throws Exception {
        return post(messages(chat)).contentType("application/json").content(json(new SendMessage(UUID.randomUUID(), text, language)));
    }

    private String stream(User user, UUID chat, String text, String language) throws Exception {
        return stream(user, chat, new SendMessage(UUID.randomUUID(), text, language));
    }

    private String stream(User user, UUID chat, SendMessage message) throws Exception {
        var result = perform(user, post(messages(chat)).contentType("application/json").content(json(message)))
                .andExpect(request().asyncStarted()).andReturn();
        result.getAsyncResult(5000);
        return mockMvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String answer(User user, UUID chat, String text, String language) throws Exception {
        var wire = stream(user, chat, text, language);
        assertThat(wire).contains("event:done").doesNotContain("event:error");
        var answer = new StringBuilder();
        for (String line : wire.lines().toList()) {
            if (line.startsWith("data:")) answer.append(objectMapper.readTree(line.substring(5)).path("text").asText());
        }
        return answer.toString();
    }
}
