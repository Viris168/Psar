package com.psar.ai;

import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.support.IntegrationTest;
import com.psar.user.entity.User;
import com.psar.user.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Import(AiFixtures.class)
@TestPropertySource(properties = {
        "app.ai.enabled=true", "app.ai.provider=ollama", "app.ai.chat-model=fixture",
        "app.ai.embedding-model=fixture", "app.ai.cost.paid-enabled=false", "app.ai.rag.enabled=false",
        "app.ai.rollout.customer-chat-paused=false", "app.ai.rollout.purchase-proposals-paused=true"
})
class CustomerReadOnlyTest extends IntegrationTest {
    @Autowired AiFixtures fixtures;
    @Autowired JwtService jwt;
    @Autowired TransactionTemplate tx;
    @MockitoBean ChatProvider provider;

    private String send(User user, UUID chat, SendMessage message) throws Exception {
        var result = mockMvc.perform(post("/api/chat/conversations/" + chat + "/messages")
                .header("Authorization", "Bearer " + jwt.createAccessToken(user))
                .contentType("application/json").content(json(message)))
                .andExpect(request().asyncStarted()).andReturn();
        result.getAsyncResult(5000);
        return mockMvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void providerOutage_customerReadsWork_andRecoveredTurnReplaysOnce() throws Exception {
        var data = tx.execute(status -> fixtures.seed());
        var customer = data.member();
        var chat = data.memberChat();
        doThrow(new IllegalStateException("private outage detail")).doAnswer(call -> {
            OfflineAi.CHAT.stream(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(provider).stream(anyList(), any());

        var turn = new SendMessage(UUID.randomUUID(), "Help me choose a laptop", "en");
        assertThat(send(customer, chat, turn)).contains("event:error").doesNotContain("private outage detail");
        assertThat(send(customer, chat, new SendMessage(UUID.randomUUID(), "my points", "en")))
                .contains("80", "event:done");
        mockMvc.perform(get("/api/chat/actions").header("Authorization",
                "Bearer " + jwt.createAccessToken(data.manager()))).andExpect(status().isForbidden());
        assertThat(send(customer, chat, turn)).contains("event:done");
        assertThat(send(customer, chat, turn)).contains("event:done");
        verify(provider, times(2)).stream(anyList(), any());
        mockMvc.perform(get("/api/chat/conversations/" + chat + "/messages")
                        .header("Authorization", "Bearer " + jwt.createAccessToken(customer)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.content.length()").value(4));
    }
}
