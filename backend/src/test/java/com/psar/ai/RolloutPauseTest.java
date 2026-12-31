package com.psar.ai;

import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.support.IntegrationTest;
import com.psar.user.entity.User;
import com.psar.user.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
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
        "app.ai.rollout.customer-chat-paused=true", "app.ai.rollout.purchase-proposals-paused=true"
})
class RolloutPauseTest extends IntegrationTest {
    @Autowired AiFixtures fixtures;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired TransactionTemplate tx;
    @MockitoBean ChatProvider provider;

    private ResultActions requestAs(User user, MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header("Authorization", "Bearer " + jwt.createAccessToken(user)));
    }

    private MockHttpServletRequestBuilder send(UUID chat, String text) throws Exception {
        return post("/api/chat/conversations/" + chat + "/messages").contentType("application/json")
                .content(json(new SendMessage(UUID.randomUUID(), text, "en")));
    }

    @Test
    void internalReadsOnly_preservesHistoryAndPendingDecisions_withoutNewWrites() throws Exception {
        var data = tx.execute(status -> fixtures.seed());
        var manager = data.manager();
        var customer = data.member();
        String chats = "/api/chat/conversations";
        String actions = "/api/chat/actions";
        requestAs(customer, post(chats)).andExpect(status().isForbidden());
        requestAs(customer, send(data.memberChat(), "my points")).andExpect(status().isForbidden());
        requestAs(customer, get(chats + "/" + data.memberChat() + "/messages")).andExpect(status().isOk());
        requestAs(data.other(), get(chats + "/" + data.memberChat() + "/messages")).andExpect(status().isNotFound());

        String draft = "propose purchase " + data.supplier() + " " + data.product() + " 5";
        requestAs(manager, send(data.managerChat(), draft)).andExpect(status().isForbidden());
        requestAs(manager, get(actions)).andExpect(status().isForbidden());
        requestAs(manager, get(actions + "/choices?kind=product")).andExpect(status().isForbidden());
        requestAs(manager, post(actions + "/" + data.action() + "/reject")).andExpect(status().isForbidden());
        requestAs(manager, post(actions + "/" + data.action() + "/confirm").contentType("application/json")
                .content(json(Map.of("costs", List.of(Map.of("productId", data.product(), "unitCost", "2.50"))))))
                .andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("select count(*) from chat_messages where conversation_id in (?,?)",
                Long.class, data.memberChat(), data.managerChat())).isZero();
        assertThat(jdbc.queryForObject("select status from ai_pending_actions where id=? and po_no is null",
                String.class, data.action())).isEqualTo("WAITING");
        assertThat(jdbc.queryForObject("select count(*) from purchase_orders", Long.class)).isEqualTo(data.purchaseOrders());
        assertThat(jdbc.queryForObject("select count(*) from stock_movements", Long.class)).isEqualTo(data.movements());

        var read = requestAs(manager, send(data.managerChat(), "sales 2024-01-31 to 2024-02-01"))
                .andExpect(request().asyncStarted()).andReturn();
        read.getAsyncResult(5000);
        var answer = mockMvc.perform(asyncDispatch(read)).andExpect(status().isOk()).andReturn()
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(answer).contains("USD 20.50", "event:done").doesNotContain("event:error");
        verifyNoInteractions(provider);
    }
}
