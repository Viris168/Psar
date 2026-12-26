package com.psar.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiConfig;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.config.AiProperties;
import com.psar.ai.controller.ChatController;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.ChatStreamService;
import com.psar.ai.service.chat.ConversationService;
import com.psar.ai.service.tool.ActiveActorResolver;
import com.psar.common.handler.SecurityErrorHandler;
import com.psar.common.security.SecurityConfig;
import com.psar.user.entity.Role;
import com.psar.user.entity.User;
import com.psar.user.repository.UserRepository;
import com.psar.user.security.JwtService;
import com.psar.user.service.UserLookupService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.Message;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = ChatController.class, properties = {
        "app.ai.timeout=PT2S", "app.ai.memory-turns=2", "app.ai.max-context-tokens=300",
        "app.ai.max-output-tokens=100", "app.ai.requests-per-minute=100", "app.ai.max-concurrent-streams=2",
        "app.ai.enabled=true", "app.ai.provider=ollama", "app.ai.chat-model=test", "app.ai.embedding-model=test"
})
@Import({SecurityConfig.class, SecurityErrorHandler.class, AiConfig.class, ConversationService.class,
        ChatStreamService.class, ChatMemory.class, ActiveActorResolver.class, ChatControllerTest.Database.class})
class ChatControllerTest {
    @TestConfiguration
    @EnableTransactionManagement
    static class Database {
        @Bean
        DriverManagerDataSource dataSource() {
            return new DriverManagerDataSource("jdbc:h2:mem:chat;MODE=PostgreSQL;DB_CLOSE_DELAY=-1;NON_KEYWORDS=POSITION");
        }

        @Bean
        DataSourceTransactionManager transactions(DriverManagerDataSource db) {
            return new DataSourceTransactionManager(db);
        }

        @Bean
        JdbcTemplate jdbc(DriverManagerDataSource db) throws IOException {
            var jdbc = new JdbcTemplate(db);
            jdbc.execute("create table users(id bigint primary key)");
            jdbc.execute("insert into users values(1),(2)");
            // Run just the conversation portion of V14, adapting PostgreSQL-only types and indexes.
            String sql = new ClassPathResource("db/migration/V14__ai_chatbot.sql")
                    .getContentAsString(StandardCharsets.UTF_8);
            sql = sql.substring(sql.indexOf("CREATE TABLE chat_conversations"), sql.indexOf("-- One request"))
                    .replace(" DEFAULT gen_random_uuid()", "")
                    .replace("TIMESTAMPTZ", "timestamp with time zone")
                    .replace("JSONB", "varchar").replace(" CHECK (jsonb_typeof(citations) = 'array')", "");
            for (String statement : sql.split(";")) if (!statement.isBlank()) jdbc.execute(statement);
            return jdbc;
        }
    }

    private static final String BASE = "/api/chat/conversations";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired AiProperties settings;
    @MockitoBean JwtService tokens;
    @MockitoBean UserRepository users;
    @MockitoBean UserLookupService lookup;
    @MockitoBean ChatProvider provider;

    @BeforeEach
    void setup() {
        jdbc.update("delete from chat_messages");
        jdbc.update("delete from chat_conversations");
        for (long id = 1; id <= 2; id++) {
            var user = mock(User.class);
            var publicId = UUID.randomUUID();
            when(user.getId()).thenReturn(id);
            when(user.getPublicId()).thenReturn(publicId);
            when(user.getRole()).thenReturn(Role.CUSTOMER);
            when(user.isActive()).thenReturn(true);
            when(tokens.parseAccessToken("user" + id)).thenReturn(publicId);
            when(users.findByPublicId(publicId)).thenReturn(Optional.of(user));
            when(lookup.activeRole(id)).thenReturn(Optional.of("CUSTOMER"));
        }
    }

    private String create() throws Exception {
        var body = mvc.perform(post(BASE).header("Authorization", "Bearer user1"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return BASE + "/" + mapper.readTree(body).get("id").asText() + "/messages";
    }

    private MvcResult send(String url, UUID id, String language) throws Exception {
        return mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                        .content(mapper.writeValueAsBytes(new SendMessage(id, "បង្វិលទំនិញ", language))))
                .andExpect(request().asyncStarted()).andReturn();
    }

    private String wire(MvcResult result) throws Exception {
        result.getAsyncResult(5000);
        return mvc.perform(asyncDispatch(result)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    void restrictsConversationsAndValidatesBeforeStreaming() throws Exception {
        mvc.perform(post(BASE)).andExpect(status().isUnauthorized());
        var url = create();
        mvc.perform(get(BASE).header("Authorization", "Bearer user2")).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get(BASE + "?size=500").header("Authorization", "Bearer user1"))
                .andExpect(jsonPath("$.size").value(100)).andExpect(jsonPath("$.totalElements").value(1));
        mvc.perform(get(url).header("Authorization", "Bearer user2")).andExpect(status().isNotFound());
        mvc.perform(post(url).header("Authorization", "Bearer user2").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "hello", "en"))))
                .andExpect(status().isNotFound());
        mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "hello", "fr"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "a".repeat(settings.maxInputChars()+1), "en"))))
                .andExpect(status().isBadRequest());
        mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "password: secret", "en"))))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from chat_messages", Long.class)).isZero();
        mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "hello ".repeat(350), "en"))))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("select count(*) from chat_messages", Long.class)).isZero();
        verifyNoInteractions(provider);
    }

    @Test
    void commitsBeforeGenerationAndRestoresOrderedKhmerAfterDone() throws Exception {
        doAnswer(call -> {
            assertThat(jdbc.queryForList("select status from chat_messages order by position", String.class))
                    .containsExactly("COMPLETED", "STREAMING");
            assertThat(call.<List<Message>>getArgument(0).getFirst().getText()).contains("Khmer");
            OfflineAi.CHAT.stream(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(provider).stream(anyList(), any());
        var url = create();
        String events = wire(send(url, OfflineAi.TURN, "km"));
        assertThat(events).containsSubsequence("event:start", "event:delta", "បង្វិលទំនិញ", "៧", "event:done");
        mvc.perform(get(url + "?page=1&size=1").header("Authorization", "Bearer user1"))
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].text").value("បង្វិលទំនិញក្នុងរយៈពេល ៧ ថ្ងៃ។"))
                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"));
        when(lookup.activeRole(1)).thenReturn(Optional.of("STAFF"));
        mvc.perform(get(url).header("Authorization", "Bearer user1")).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void roleChangeDuringGenerationStopsTheReplyBeforeDisclosure() throws Exception {
        doAnswer(call -> {
            when(lookup.activeRole(1)).thenReturn(Optional.of("STAFF"));
            call.<Consumer<String>>getArgument(1).accept("restricted answer");
            return null;
        }).when(provider).stream(anyList(), any());
        var url = create();
        assertThat(wire(send(url, UUID.randomUUID(), "en"))).contains("event:error")
                .doesNotContain("restricted answer", "event:done");
        mvc.perform(get(url).header("Authorization", "Bearer user1")).andExpect(jsonPath("$.totalElements").value(0));
    }

    @Test
    void providerFailureNeverStoresPartialReplyOrLeaksException() throws Exception {
        doAnswer(call -> {
            OfflineAi.FAILING.stream(call.getArgument(0), call.getArgument(1));
            return null;
        }).when(provider).stream(anyList(), any());
        var url = create();
        assertThat(wire(send(url, UUID.randomUUID(), "en"))).contains("event:error")
                .doesNotContain("event:done", "private provider detail");
        mvc.perform(get(url).header("Authorization", "Bearer user1"))
                .andExpect(jsonPath("$.content[1].status").value("FAILED"))
                .andExpect(jsonPath("$.content[1].text").value(""));
    }

    @Test
    void onlyOwnerCanCancelAnActiveStream() throws Exception {
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("first");
            started.countDown();
            try {
                Thread.sleep(10000);
            } catch (InterruptedException ex) {
                interrupted.countDown();
            }
            return null;
        }).when(provider).stream(anyList(), any());
        var url = create();
        var id = UUID.randomUUID();
        var result = send(url, id, "en");
        assertThat(started.await(3, TimeUnit.SECONDS)).isTrue();
        mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "competing turn", "en"))))
                .andExpect(status().isConflict());
        String cancel = url + "/" + id + "/stream";
        mvc.perform(delete(cancel).header("Authorization", "Bearer user2")).andExpect(status().isNotFound());
        mvc.perform(delete(cancel).header("Authorization", "Bearer user1")).andExpect(status().isNoContent());
        assertThat(interrupted.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(wire(result)).contains("first").doesNotContain("event:done");
        assertThat(jdbc.queryForObject("select status from chat_messages where role='ASSISTANT'", String.class))
                .isEqualTo("INTERRUPTED");
    }

    private void pair(String role, String question, String answer, String status) {
        UUID id = UUID.randomUUID();
        String sql = """
                insert into chat_messages(id,conversation_id,client_message_id,role,actor_role,language,status,content)
                select ?,id,?,?,?,'en',?,? from chat_conversations
                """;
        jdbc.update(sql, UUID.randomUUID(), id, "USER", role, "COMPLETED", question);
        jdbc.update(sql, UUID.randomUUID(), id, "ASSISTANT", role, status, answer);
    }

    @Test
    void remembersOnlyRecentAuthorizedCompletePairsInOrder() throws Exception {
        var url = create();
        pair("CUSTOMER", "old", "forgotten", "COMPLETED");
        pair("CUSTOMER", "one", "first", "COMPLETED");
        pair("CUSTOMER", "two", "second", "COMPLETED");
        pair("CUSTOMER", "failed", "partial", "FAILED");
        pair("CUSTOMER", "cancelled", "partial", "INTERRUPTED");
        pair("MANAGER", "stock", "restricted", "COMPLETED");
        doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("ok");
            return null;
        }).when(provider).stream(anyList(), any());
        assertThat(wire(send(url, UUID.randomUUID(), "km"))).contains("event:done");
        verify(provider).stream(argThat(messages -> messages.stream().skip(1).map(Message::getText).toList()
                .equals(List.of("one", "first", "two", "second", "បង្វិលទំនិញ"))), any());
    }

    @Test
    void dropsWholePairsAndStopsBeforeSendingExcessOutput() throws Exception {
        var url = create();
        pair("CUSTOMER", "big", "answer ".repeat(350), "COMPLETED");
        doAnswer(call -> {
            var delta = call.<Consumer<String>>getArgument(1);
            delta.accept("allowed ".repeat(60));
            delta.accept("overflow ".repeat(60));
            return null;
        }).when(provider).stream(anyList(), any());
        assertThat(wire(send(url, UUID.randomUUID(), "en")))
                .contains("allowed", "AI_RATE_LIMITED").doesNotContain("overflow", "event:done");
        verify(provider).stream(argThat(messages -> messages.size() == 2), any());
        assertThat(jdbc.queryForObject("select content from chat_messages where status='FAILED'", String.class)).isEmpty();
    }

    @Test
    void stalledProviderTimesOutWithoutAnotherDeltaAndReleasesCapacity() throws Exception {
        var interrupted = new CountDownLatch(1);
        doAnswer(call -> {
            try {
                Thread.sleep(10000);
            } catch (InterruptedException expected) {
                interrupted.countDown();
            }
            return null;
        }).doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("recovered");
            return null;
        }).when(provider).stream(anyList(), any());
        var url = create();
        var result = send(url, UUID.randomUUID(), "en");
        assertThat(wire(result)).contains("event:error", "AI_TIMEOUT").doesNotContain("event:done");
        assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(wire(send(url, UUID.randomUUID(), "en"))).contains("recovered", "event:done");
    }

    @Test
    void rejectsExcessStreamsBeforeReservation() throws Exception {
        var started = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            call.<Consumer<String>>getArgument(1).accept("ok");
            return null;
        }).when(provider).stream(anyList(), any());
        String first = create(), second = create(), third = create();
        var a = send(first, UUID.randomUUID(), "en");
        var b = send(second, UUID.randomUUID(), "km");
        try {
            assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
            mvc.perform(post(third).header("Authorization", "Bearer user1").contentType("application/json")
                    .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "hello", "en"))))
                    .andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("AI_RATE_LIMITED"));
            assertThat(jdbc.queryForObject("select count(*) from chat_messages", Long.class)).isEqualTo(4);
        } finally {
            release.countDown();
        }
        assertThat(wire(a)).contains("event:done");
        assertThat(wire(b)).contains("event:done");
        assertThat(wire(send(third, UUID.randomUUID(), "en"))).contains("event:done");
    }
}
