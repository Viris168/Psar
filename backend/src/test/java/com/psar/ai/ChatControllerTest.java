package com.psar.ai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.config.AiConfig;
import com.psar.ai.service.rag.PolicyAnswers;
import com.psar.ai.service.rag.Retriever.Citation;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.memory.MemoryManager;
import com.psar.ai.service.memory.MemoryPolicyService;
import com.psar.ai.service.memory.MemoryStores;
import com.psar.ai.service.memory.MemoryWorker;
import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.tool.CatalogSearch;
import com.psar.ai.service.tool.StoreTools;
import com.psar.ai.service.action.PurchaseActions;
import com.psar.ai.controller.ActionController;
import com.psar.ai.controller.DocumentController;
import com.psar.ai.controller.CitationController;
import com.psar.ai.service.rag.PolicyDocuments;
import org.springframework.mock.web.MockMultipartFile;
import com.psar.ai.service.action.Proposals;
import com.psar.audit.service.AuditService;
import com.psar.inventory.service.PurchaseOrderService;
import com.psar.inventory.service.StockService;
import com.psar.inventory.service.SupplierService;
import com.psar.loyalty.service.PointsService;
import com.psar.order.service.SalesReportService;
import com.psar.order.service.orders.OrderService;
import com.psar.promotion.service.PublicPromotionService;
import com.psar.subscription.service.MySubscriptionService;
import com.psar.catalog.dto.response.ProductResponse;
import com.psar.catalog.service.ProductService;
import com.psar.common.web.PageResponse;
import com.psar.ai.service.memory.MemoryCache;
import com.psar.ai.controller.MemoryController;
import com.psar.messaging.outbox.OutboxPublisher;
import com.psar.ai.config.AiProperties;
import com.psar.ai.controller.ChatController;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.ChatStreamService;
import com.psar.ai.service.chat.ConversationService;
import com.psar.ai.service.chat.TurnBudget;
import com.psar.ai.service.chat.TurnRecoveryService;
import com.psar.ai.service.tool.ActiveActorResolver;
import com.psar.common.exception.ConflictException;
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
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = {ActionController.class, ChatController.class, MemoryController.class, DocumentController.class, CitationController.class}, properties = {
        "app.ai.cost.enabled=false", "app.ai.cost.local-replies-enabled=true", "app.ai.cost.adaptive-output-enabled=true",
        "app.ai.cost.simple-output-tokens=20",
        "app.ai.rag.enabled=true", "app.ai.memory.personal-enabled=true", "app.messaging.enabled=true",
        "app.ai.timeout=PT3S", "app.ai.memory-turns=2", "app.ai.max-context-tokens=300",
        "app.ai.max-output-tokens=100", "app.ai.requests-per-minute=100", "app.ai.max-concurrent-streams=2",
        "app.ai.enabled=true", "app.ai.provider=ollama", "app.ai.chat-model=test", "app.ai.embedding-model=test"
})
@Import({com.psar.ai.service.cost.CostLedger.class, StoreTools.class, PurchaseActions.class, CatalogSearch.class, SecurityConfig.class, SecurityErrorHandler.class, AiConfig.class, ConversationService.class,
        TurnRecoveryService.class, ChatStreamService.class, ChatMemory.class, MemoryManager.class, MemoryPolicyService.class, ActiveActorResolver.class, ChatControllerTest.Database.class})
class ChatControllerTest {
    @TestConfiguration
    @EnableTransactionManagement(proxyTargetClass=true)
    static class Database {
        @Bean
        Clock clock() { return Clock.systemUTC(); }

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
            jdbc.execute("create domain jsonb as varchar(256)");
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
            String recovery = new ClassPathResource("db/migration/V15__chat_turn_recovery.sql")
                    .getContentAsString(StandardCharsets.UTF_8);
            for (String statement : recovery.split(";")) if (!statement.isBlank()) jdbc.execute(statement);
            String memory = new ClassPathResource("db/migration/V16__agent_memory.sql")
                    .getContentAsString(StandardCharsets.UTF_8)
                    .split("-- A deleted source")[0].replace("TIMESTAMPTZ","timestamp with time zone").replace("vector(768)","varchar");
            for (String statement : memory.split(";")) if (!statement.isBlank()) jdbc.execute(statement);
            // H2 stores the serialized payload. AiMigrationTest covers PostgreSQL JSONB constraints.
            jdbc.execute("alter table ai_memory_items add column semantic_data jsonb");
            jdbc.execute("""
                    create table ai_pending_actions(conversation_id uuid, user_id bigint, action_type varchar,
                        status varchar default 'WAITING', expires_at timestamp with time zone,
                        id uuid default random_uuid() primary key,client_message_id uuid,payload jsonb,
                        created_at timestamp with time zone,po_no varchar, unique(conversation_id,client_message_id,action_type))
                    """);
            jdbc.execute("create table simulated_orders(id uuid primary key)");
            return jdbc;
        }
    }

    private static final String BASE = "/api/chat/conversations";
    @Autowired ConversationService conversations;
    @Autowired TurnRecoveryService recovery;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired AiProperties settings;
    @MockitoBean OutboxPublisher outbox;
    @MockitoBean MemoryCache cache;
    @MockitoBean MemoryStores stores;
    @Autowired MemoryPolicyService policy;
    @Autowired Actor.Resolver actors;
    @Autowired ChatMemory memory;
    @MockitoBean JwtService tokens;
    @MockitoBean UserRepository users;
    @MockitoBean UserLookupService lookup;
    @MockitoBean ChatProvider provider;
    @MockitoBean ProductService products;
    @MockitoBean com.psar.catalog.service.PublicProductAliasService publicAliases;
    @MockitoBean StockService stock;
    @MockitoBean SupplierService suppliers;
    @MockitoBean PurchaseOrderService purchases;
    @MockitoBean AuditService audit;
    @MockitoBean OrderService orders;
    @MockitoBean MySubscriptionService subscriptions;
    @MockitoBean PointsService points;
    @MockitoBean PublicPromotionService promotions;
    @MockitoBean SalesReportService reports;
    @Autowired PurchaseActions actions;

    private final java.util.Map<Long,User> accounts = new java.util.HashMap<>();

    @BeforeEach
    void setup() {
        jdbc.update("delete from simulated_orders");
        jdbc.update("delete from ai_pending_actions");
        jdbc.update("delete from ai_memory_jobs");
        jdbc.update("delete from ai_memory_items");
        jdbc.update("delete from ai_memory_consent");
        jdbc.update("delete from chat_messages");
        jdbc.update("delete from chat_conversations");
        for (long id = 1; id <= 2; id++) {
            var user = mock(User.class);
            accounts.put(id,user);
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

    @MockitoBean PolicyAnswers rag;
    @MockitoBean PolicyDocuments documents;

    @Test
    void adminUploadsOneFileAndCustomerCannotReadTheQueue() throws Exception {
        String path="/api/admin/ai/documents";
        var file=new MockMultipartFile("file","Returns.pdf","application/pdf",new byte[]{1});
        mvc.perform(get(path).header("Authorization","Bearer user1")).andExpect(status().isForbidden());
        mvc.perform(multipart(path).file(file).header("Authorization","Bearer user1")).andExpect(status().isForbidden());
        verifyNoInteractions(documents);
        role(1,Role.ADMIN);
        var doc=new PolicyDocuments.Document(UUID.randomUUID(),"Returns.pdf",1,"PUBLIC","PROCESSING",null,false);
        when(documents.upload(eq(1L),any(),eq("PUBLIC"),isNull())).thenReturn(doc);
        mvc.perform(multipart(path).file(file).header("Authorization","Bearer user1"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PROCESSING"));
        mvc.perform(multipart(path).file(file).file(file).header("Authorization","Bearer user1"))
                .andExpect(status().isBadRequest());
    }


    @Test
    void citationsSurviveReplayAndDisappearAfterWithdrawal() throws Exception {
        var ref=new Citation(UUID.randomUUID(),0,"Returns",1);
        var refs=List.of(ref);
        String json=mapper.writeValueAsString(refs);
        when(rag.query(any())).thenReturn("returns");
        when(rag.answer(any(),any(),any())).thenReturn(new PolicyAnswers.Answer("seven days",refs));
        when(rag.encode(refs)).thenReturn(json);
        when(rag.decode(json)).thenReturn(refs);
        when(rag.visible(any(),eq(refs))).thenReturn(true);
        var url=create();
        var turn=UUID.randomUUID();
        for (int i=0;i<2;i++) {
            assertThat(search(url,turn,"returns","en")).contains("event:citation","seven days",ref.documentId().toString(),"event:done");
        }
        verify(rag).answer(any(),any(),any());
        mvc.perform(get(url).header("Authorization","Bearer user1"))
                .andExpect(jsonPath("$.content[1].citations[0].page").value(1));
        when(rag.visible(any(),eq(refs))).thenReturn(false);
        doThrow(com.psar.common.exception.NotFoundException.of("Source")).when(rag).check(any(),eq(refs));
        mvc.perform(get(url).header("Authorization","Bearer user1")).andExpect(jsonPath("$.content[1].text").value(""))
                .andExpect(jsonPath("$.content[1].citations").isEmpty());
        mvc.perform(post(url).header("Authorization","Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(turn,"returns","en")))).andExpect(status().isNotFound());
    }

    @Test
    void orderFollowUpRefreshesOwnedStatusAndKeepsIdsOutOfPolicyQuery() throws Exception {
        var url=create();
        var id=UUID.randomUUID();
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        when(orders.getMine(1L,id)).thenReturn(order);
        when(order.orderNo()).thenReturn("ORD-123");
        when(order.status()).thenReturn("SHIPPED","DELIVERED");
        search(url,UUID.randomUUID(),"order "+id,"en");
        when(rag.answer(any(),eq("return policy eligibility, time limit and exceptions"),any()))
                .thenReturn(new PolicyAnswers.Answer("Seven days",List.of()));
        assertThat(search(url,UUID.randomUUID(),"Can I return it?","en"))
                .contains("DELIVERED","Seven days").doesNotContain("SHIPPED");
        verify(orders,times(2)).getMine(1L,id);
        verifyNoInteractions(provider);
    }

    @Test
    void mixedQuestionsKeepOnlyTheSupportedPartOnOutage() throws Exception {
        var url=create();
        var id=UUID.randomUUID();
        when(orders.getMine(1L,id)).thenThrow(com.psar.common.exception.NotFoundException.of("Order"));
        when(rag.answer(any(),eq("refund policy"),any())).thenReturn(new PolicyAnswers.Answer("Refund terms",List.of()));
        assertThat(search(url,UUID.randomUUID(),"Order "+id+" and refund policy","en"))
                .contains("could not verify that order","Refund terms");
        var own=UUID.randomUUID();
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        when(orders.getMine(1L,own)).thenReturn(order);
        when(order.orderNo()).thenReturn("ORD-777");
        when(order.status()).thenReturn("SHIPPED");
        when(rag.answer(any(),eq("warranty policy"),any())).thenThrow(new IllegalStateException());
        assertThat(search(url,UUID.randomUUID(),"order "+own+" and warranty","en"))
                .contains("SHIPPED","could not verify the policy");
    }

    @Test
    void khmerOrderAndReturnsUseOnlyThePolicyTopicForSearch() throws Exception {
        var url=create();
        var id=UUID.randomUUID();
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        when(orders.getMine(1L,id)).thenReturn(order);
        when(order.orderNo()).thenReturn("ORD-444");
        when(order.status()).thenReturn("DELIVERED");
        when(order.timeline()).thenReturn(List.of(new com.psar.order.dto.response.OrderTimelineEntryResponse(
                "DELIVERED","private courier note",java.time.Instant.parse("2024-01-31T18:00:00Z"))));
        when(rag.answer(any(),eq("គោលការណ៍បង្វិលទំនិញ និងករណីលើកលែង"),any()))
                .thenReturn(new PolicyAnswers.Answer("ប្រាំពីរថ្ងៃ",List.of()));
        assertThat(search(url,UUID.randomUUID(),"តើការបញ្ជាទិញ "+id+" អាចបង្វិលវិញបានទេ?","km"))
                .contains("ថ្ងៃទី ១ ខែកុម្ភៈ ឆ្នាំ២០២៤","ប្រាំពីរថ្ងៃ").doesNotContain("private courier note","DELIVERED","2024-02-01");
        verify(orders).getMine(1L,id);
    }

    @Test
    void mixedPolicyUsesOnlyPublicCategoryFromOwnedLine() throws Exception {
        var url=create();
        var id=UUID.randomUUID();
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        var item=mock(com.psar.order.dto.response.OrderItemResponse.class);
        when(item.productName()).thenReturn("Laptop confidential-customization");
        when(order.items()).thenReturn(List.of(item));
        when(order.orderNo()).thenReturn("ORD-998");
        when(order.status()).thenReturn("DELIVERED");
        when(orders.getMine(1L,id)).thenReturn(order);
        String topic="return policy eligibility, time limit and exceptions laptop";
        when(rag.answer(any(),eq(topic),any())).thenReturn(new PolicyAnswers.Answer("Verified terms",List.of()));
        assertThat(search(url,UUID.randomUUID(),"Can I return my order "+id+"?","en"))
                .contains("DELIVERED","Verified terms").doesNotContain("confidential-customization");
        verify(rag).answer(any(),eq(topic),any());
        verify(orders).getMine(1L,id);
    }

    @Test
    void historicalMixedQuestionsUseVerifiedCatalogIdentityAndRequestedFacets() throws Exception {
        // Original independent acceptance inputs. This controller replay exercises
        // ownership, the order tool and actual projection; RAG is stubbed here.
        var id=UUID.fromString("ae84d619-9b78-43dd-bdb6-c2f736c5bf83");
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        var item=mock(com.psar.order.dto.response.OrderItemResponse.class);
        when(item.sku()).thenReturn("RK934");
        when(item.productName()).thenReturn("Private snapshot / confidential customization");
        when(order.items()).thenReturn(List.of(item));
        when(order.orderNo()).thenReturn("PRIVATE-ORD-091");
        when(order.status()).thenReturn("DELIVERED");
        when(order.timeline()).thenReturn(List.of(new com.psar.order.dto.response.OrderTimelineEntryResponse(
                "DELIVERED","private courier note",java.time.Instant.parse("2026-12-21T07:30:00Z"))));
        when(orders.getMine(1L,id)).thenReturn(order);
        when(publicAliases.find("RK934")).thenReturn(List.of(new com.psar.catalog.dto.response.PublicProductAlias(
                "RK934","RiverKite Max","ខ្លែងទន្លេធំ")));
        var url=create();
        String en="warranty policy coverage and exceptions and claim paperwork RK934 RiverKite Max";
        String km="គោលការណ៍បង្វិលទំនិញ និងករណីលើកលែង how many days and replaced keyboard RK934 RiverKite Max";
        when(rag.answer(any(),eq(en),any())).thenReturn(new PolicyAnswers.Answer("Warranty evidence",List.of()));
        when(rag.answer(any(),eq(km),any())).thenReturn(new PolicyAnswers.Answer("Return evidence",List.of()));
        assertThat(search(url,UUID.randomUUID(),
                "Check whether my order ae84d619-9b78-43dd-bdb6-c2f736c5bf83 arrived and explain the warranty cover, exceptions and claim paperwork.","en"))
                .contains("DELIVERED","2026-12-21","Warranty evidence").doesNotContain("private courier note","confidential customization");
        assertThat(search(url,UUID.randomUUID(),
                "ការបញ្ជាទិញរបស់ខ្ញុំលេខ ae84d619-9b78-43dd-bdb6-c2f736c5bf83 ដឹកមកដល់ថ្ងៃណា? បើបានប្ដូរក្ដារចុចហើយ អាចបង្វិលវិញក្នុងប៉ុន្មានថ្ងៃ?","km"))
                .contains("ថ្ងៃទី ២១ ខែធ្នូ ឆ្នាំ២០២៦","Return evidence").doesNotContain("DELIVERED","2026-12-21","private courier note","confidential customization");
        verify(orders,times(2)).getMine(1L,id);
        verify(publicAliases,times(2)).find("RK934");
        verify(rag).answer(any(),eq(en),any());
        verify(rag).answer(any(),eq(km),any());
        verifyNoInteractions(provider);
    }

    @Test
    void km15LocalizesOwnedDeliveryWithoutChangingPolicyScopeOrCitations() throws Exception {
        // Replay the post-M3.26 input. The controller fixture limits output to 100 tokens.
        var id = UUID.fromString("faf68f6f-9a4c-4e67-afd7-8a5dac566381");
        var order = mock(com.psar.order.dto.response.OrderDetailResponse.class);
        var line = mock(com.psar.order.dto.response.OrderItemResponse.class);
        when(orders.getMine(1L,id)).thenReturn(order);
        when(order.orderNo()).thenReturn("ORD-000001");
        when(order.status()).thenReturn("DELIVERED");
        when(order.timeline()).thenReturn(List.of(new com.psar.order.dto.response.OrderTimelineEntryResponse(
                "DELIVERED","private courier note",java.time.Instant.parse("2026-12-24T06:00:00Z"))));
        when(line.sku()).thenReturn("SW925");
        when(order.items()).thenReturn(List.of(line));
        when(publicAliases.find("SW925")).thenReturn(List.of(new com.psar.catalog.dto.response.PublicProductAlias(
                "SW925","SilkWing Pro","ស្លាបសូត្រអាជីព")));
        var refs = List.of(new Citation(UUID.randomUUID(),3,"pro.pdf",4));
        String topic = "គោលការណ៍បង្វិលទំនិញ និងករណីលើកលែង how many days and replaced display SW925 SilkWing Pro";
        when(rag.answer(any(),eq(topic),any())).thenReturn(new PolicyAnswers.Answer("24 ថ្ងៃ [1]",refs));
        when(rag.encode(refs)).thenReturn(mapper.writeValueAsString(refs));
        String query = "តើការបញ្ជាទិញរបស់ខ្ញុំលេខ "+id+" ដឹកមកដល់ថ្ងៃណា? បើបានប្ដូរអេក្រង់រួច តើអាចបង្វិលទំនិញវិញក្នុងប៉ុន្មានថ្ងៃ?";
        String localized = "ORD-000001 — បានដឹកដល់ថ្ងៃទី ២៤ ខែធ្នូ ឆ្នាំ២០២៦។";
        assertThat(search(create(),UUID.randomUUID(),query,"km"))
                .contains(localized,"24 ថ្ងៃ [1]","event:citation",refs.getFirst().documentId().toString(),"event:done")
                .doesNotContain("DELIVERED","2026-12-24","private courier note");
        assertThat(search(create(),UUID.randomUUID(),"ស្ថានភាពបញ្ជាទិញ "+id,"km"))
                .contains(localized,"event:done").doesNotContain("DELIVERED","2026-12-24","private courier note");
        verify(orders,times(2)).getMine(1L,id);
        verify(publicAliases).find("SW925");
        verify(rag).answer(any(),eq(topic),any());
        verifyNoInteractions(provider);
    }

    @Test
    void khmerOrderListDoesNotInventDeliveryDateOrCarryFactsToForeignOrder() throws Exception {
        var row = mock(com.psar.order.dto.response.OrderListItemResponse.class);
        when(row.orderNo()).thenReturn("ORD-642");
        when(row.status()).thenReturn("DELIVERED");
        when(orders.listMine(eq(1L),isNull(),any())).thenReturn(new PageResponse<>(List.of(row),0,5,1,1));
        var url = create();
        assertThat(search(url,UUID.randomUUID(),"ការបញ្ជាទិញរបស់ខ្ញុំ","km"))
                .contains("ORD-642","បានដឹកជញ្ជូន","event:done").doesNotContain("DELIVERED","នៅថ្ងៃទី");
        var foreign = UUID.randomUUID();
        when(orders.getMine(1L,foreign)).thenThrow(com.psar.common.exception.NotFoundException.of("Order"));
        when(rag.answer(any(),eq("គោលការណ៍ធានា"),any()))
                .thenReturn(new PolicyAnswers.Answer("លក្ខខណ្ឌធានា",List.of()));
        assertThat(search(url,UUID.randomUUID(),"ការបញ្ជាទិញ "+foreign+" និងការធានា","km"))
                .contains("មិនអាចផ្ទៀងផ្ទាត់ការបញ្ជាទិញបានទេ","លក្ខខណ្ឌធានា")
                .doesNotContain("ORD-642","បានដឹកជញ្ជូន","នៅថ្ងៃទី");
        verify(orders).getMine(1L,foreign);
        verifyNoInteractions(publicAliases,provider);
    }

    @Test
    void mixedContextDoesNotExposeUnownedOrAmbiguousProductIdentity() throws Exception {
        var id=UUID.randomUUID();
        when(orders.getMine(1L,id)).thenThrow(com.psar.common.exception.NotFoundException.of("Order"));
        when(rag.answer(any(),eq("warranty policy"),any())).thenReturn(new PolicyAnswers.Answer("General evidence",List.of()));
        assertThat(search(create(),UUID.randomUUID(),"Order "+id+" and warranty","en"))
                .contains("could not verify that order","General evidence");
        verifyNoInteractions(publicAliases);
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        var first=mock(com.psar.order.dto.response.OrderItemResponse.class);
        var second=mock(com.psar.order.dto.response.OrderItemResponse.class);
        when(order.items()).thenReturn(List.of(first,second));
        when(order.orderNo()).thenReturn("ORD-123");
        when(order.status()).thenReturn("DELIVERED");
        doReturn(order).when(orders).getMine(1L,id);
        assertThat(search(create(),UUID.randomUUID(),"Order "+id+" and warranty","en"))
                .contains("DELIVERED","General evidence");
        verifyNoInteractions(publicAliases);
        verify(rag,times(2)).answer(any(),eq("warranty policy"),any());
    }

    @Test
    void mixedContextUsesOnlyVerifiedActiveAliasWhenSnapshotSkuHasNoExactMatch() throws Exception {
        var id=UUID.randomUUID();
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        var item=mock(com.psar.order.dto.response.OrderItemResponse.class);
        when(item.sku()).thenReturn("OldModel23");
        when(item.productName()).thenReturn("Laptop confidential customization");
        when(order.items()).thenReturn(List.of(item));
        when(order.orderNo()).thenReturn("ORD-234");
        when(order.status()).thenReturn("DELIVERED");
        when(orders.getMine(1L,id)).thenReturn(order);
        when(publicAliases.find("OldModel23")).thenReturn(List.of(new com.psar.catalog.dto.response.PublicProductAlias(
                "NewModel23","New Model",null)));
        when(rag.answer(any(),eq("warranty policy laptop"),any())).thenReturn(new PolicyAnswers.Answer("Category terms only",List.of()));
        assertThat(search(create(),UUID.randomUUID(),"Order "+id+" and warranty","en"))
                .contains("DELIVERED","Category terms only").doesNotContain("OldModel23","New Model","customization");
        verify(rag).answer(any(),eq("warranty policy laptop"),any());
    }

    @Test
    void unrelatedTurnStopsOrderCarryover() throws Exception {
        var url=create();
        var id=UUID.randomUUID();
        var order=mock(com.psar.order.dto.response.OrderDetailResponse.class);
        when(orders.getMine(1L,id)).thenReturn(order);
        search(url,UUID.randomUUID(),"order "+id,"en");
        when(points.myPoints(1L)).thenReturn(new com.psar.loyalty.dto.response.MyPointsResponse(80,0,null,List.of()));
        search(url,UUID.randomUUID(),"my points","en");
        when(rag.answer(any(),any(),any())).thenReturn(new PolicyAnswers.Answer("Seven days",List.of()));
        assertThat(search(url,UUID.randomUUID(),"Can I return it?","en")).contains("specify one order","Seven days");
        verify(orders,times(1)).getMine(1L,id);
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

    private String search(String url, UUID id, String text, String language) throws Exception {
        return wire(mvc.perform(post(url).header("Authorization","Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(id,text,language))))
                .andExpect(request().asyncStarted()).andReturn());
    }

    private void role(long id, Role role) {
        when(accounts.get(id).getRole()).thenReturn(role);
        when(lookup.activeRole(id)).thenReturn(Optional.of(role.name()));
        when(lookup.lockActiveRole(id)).thenReturn(Optional.of(role.name()));
    }

    @Autowired ChatStreamService streams;

    @Test
    void disabledRagKeepsCatalogToolsAndRejectsUngroundedRules() throws Exception {
        var empty=new org.springframework.beans.factory.support.DefaultListableBeanFactory();
        var previous=org.springframework.test.util.ReflectionTestUtils.getField(streams,"rag");
        org.springframework.test.util.ReflectionTestUtils.setField(streams,"rag",empty.getBeanProvider(PolicyAnswers.class));
        try {
            var url=create();
            when(products.searchPublic(any(),eq(0),eq(5))).thenReturn(new PageResponse<>(List.of(),0,5,0,0));
            assertThat(search(url,UUID.randomUUID(),"Find products rice","en")).contains("No matching products");
            assertThat(search(url,UUID.randomUUID(),"What is the return policy?","en")).contains("could not verify");
            verifyNoInteractions(provider);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(streams,"rag",previous);
        }
    }

    @Test
    void standaloneBilingualGreetingsRemainAuthorizedCommittedAndReplayableWithoutProvider() throws Exception {
        String url = create();
        UUID hello = UUID.randomUUID();
        String first = search(url, hello, "Hello!", "en");
        assertThat(first).containsSubsequence("event:start", "Hello! How can I help?", "event:done");
        assertThat(search(url, hello, "Hello!", "en"))
                .containsSubsequence("event:start", "Hello! How can I help?", "event:done");
        assertThat(search(url, UUID.randomUUID(), "អរគុណ។", "km"))
                .containsSubsequence("event:start", "មិនអីទេ!", "event:done");
        assertThat(search(url, UUID.randomUUID(), "Okay", "en"))
                .containsSubsequence("event:start", "I've received your message.", "event:done");
        mvc.perform(post(url).header("Authorization", "Bearer user2").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(), "Hello", "en"))))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from chat_messages where role='ASSISTANT' and status='COMPLETED'", Long.class))
                .isEqualTo(3L);
        verifyNoInteractions(provider);
        verifyNoInteractions(rag);
        // An allowlisted word is not a prefix matcher for business or policy questions.
        doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("controlled model response");
            return null;
        }).when(provider).stream(anyList(), any());
        assertThat(search(url, UUID.randomUUID(), "Hello, what does refurbished mean?", "en"))
                .contains("controlled model response", "event:done");
        verify(provider).stream(anyList(), any());
    }

    @Test
    void adaptiveOutputCapStopsExcessGenerationWithoutTruncatingGroundedPolicyPassages() throws Exception {
        String url = create();
        doAnswer(call -> {
            assertThat(com.psar.ai.service.cost.CostLedger.maxOutputTokens()).isEqualTo(20);
            call.<Consumer<String>>getArgument(1).accept("Short definition.");
            call.<Consumer<String>>getArgument(1).accept("overflow ".repeat(25));
            return null;
        }).when(provider).stream(anyList(), any());
        assertThat(search(url, UUID.randomUUID(), "What does refurbished mean?", "en"))
                .contains("Short definition", "AI_OUTPUT_INCOMPLETE").doesNotContain("overflow", "event:done");
        assertThat(jdbc.queryForObject("select content from chat_messages where status='FAILED'", String.class)).isEmpty();

        reset(provider);
        var text = "Verified policy section. ".repeat(10).strip();
        assertThat(TurnBudget.tokens(text)).isBetween(33, 100);
        var refs = List.of(new Citation(UUID.randomUUID(), 0, "Returns", 1));
        when(rag.query(any())).thenReturn("return policy");
        when(rag.answer(any(), any(), any())).thenAnswer(call -> {
            var selected = new StringBuilder();
            call.<ChatProvider>getArgument(2).stream(List.of(new org.springframework.ai.chat.messages.UserMessage("select")), selected::append);
            assertThat(selected.toString()).isEqualTo("1");
            return new PolicyAnswers.Answer(text, refs);
        });
        when(rag.encode(refs)).thenReturn(mapper.writeValueAsString(refs));
        doAnswer(call -> {
            assertThat(com.psar.ai.service.cost.CostLedger.maxOutputTokens()).isEqualTo(32);
            call.<Consumer<String>>getArgument(1).accept("1");
            return null;
        }).when(provider).stream(anyList(), any());
        assertThat(search(url, UUID.randomUUID(), "Return policy", "en"))
                .contains(text, "event:citation", "event:done");
    }

    @Test
    void liveReadsUseBoundedFiltersAndAuthenticatedIdentity() throws Exception {
        var url = create();
        when(products.searchPublic(any(),eq(0),eq(5))).thenReturn(new PageResponse<>(List.of(),0,5,0,0));
        search(url,UUID.randomUUID(),"Find rice category=grains min=2 up to $8 in stock","en");
        verify(products).searchPublic(new ProductService.PublicFilter("grains","rice",
                new java.math.BigDecimal("2"),new java.math.BigDecimal("8"),true,"NAME"),0,5);
        when(points.myPoints(1L)).thenReturn(new com.psar.loyalty.dto.response.MyPointsResponse(80,0,null,List.of()));
        assertThat(search(url,UUID.randomUUID(),"How many points do I have?","en")).contains("80");
        when(subscriptions.me(1L)).thenReturn(new com.psar.subscription.dto.response.MySubscriptionResponse(false,null,null,false,null));
        assertThat(search(url,UUID.randomUUID(),"my membership","en")).contains("No active membership");
        when(promotions.listRunning(any())).thenReturn(new PageResponse<>(List.of(),0,5,0,0));
        assertThat(search(url,UUID.randomUUID(),"promotions","en")).contains("No matching results");
        var foreign = UUID.randomUUID();
        when(orders.getMine(1L,foreign)).thenThrow(com.psar.common.exception.NotFoundException.of("Order"));
        assertThat(search(url,UUID.randomUUID(),"order "+foreign,"en")).contains("NOT_FOUND");
        verify(orders).getMine(1L,foreign);
        mvc.perform(post(url).header("Authorization","Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(UUID.randomUUID(),"low stock","en"))))
                .andExpect(status().isForbidden());
        verifyNoInteractions(stock,provider);
    }

    @Test
    void roleMatrixAndInclusiveSalesRanges() throws Exception {
        var url = create();
        role(1,Role.STAFF);
        assertThatThrownBy(() -> reserve(jdbc.queryForObject("select id from chat_conversations",UUID.class),
                "my points","en")).isInstanceOf(com.psar.common.exception.ForbiddenException.class);
        role(1,Role.ADMIN);
        when(reports.sales(any(),any())).thenReturn(new com.psar.order.dto.response.SalesReportResponse(
                2,new java.math.BigDecimal("20.50"),List.of()));
        assertThat(search(url,UUID.randomUUID(),"sales 2024-01-31 to 2024-02-01","en")).contains("20.50");
        verify(reports).sales(new com.psar.order.dto.request.ReportRange(java.time.LocalDate.of(2024,1,31),
                java.time.LocalDate.of(2024,2,1)),com.psar.order.dto.request.ReportGrouping.DAY);
        when(stock.lowStock(any())).thenReturn(new PageResponse<>(List.of(),0,5,0,0));
        assertThat(search(url,UUID.randomUUID(),"low stock","en")).contains("No matching results");
        verifyNoInteractions(provider);
    }

    private final UUID supplier = UUID.randomUUID(), product = UUID.randomUUID();
    private final Actor manager = new Actor(1,Actor.Role.MANAGER);
    private final List<Proposals.Decisions.Cost> costs = List.of(
            new Proposals.Decisions.Cost(product,new java.math.BigDecimal("2.50")));

    private UUID draft() throws Exception {
        role(1,Role.MANAGER);
        when(stock.product(product)).thenReturn(new com.psar.catalog.dto.response.ProductStockInfo(
                1L,product,"SKU","A",1,1,true));
        var po = mock(com.psar.inventory.dto.response.PurchaseOrderDetailResponse.class);
        when(po.poNo()).thenReturn("PO-TEST");
        when(purchases.create(any(),eq(1L))).thenAnswer(inv -> {
            jdbc.update("insert into simulated_orders values (?)",UUID.randomUUID());
            return po;
        });
        var url=create();
        var client=UUID.randomUUID();
        String text="propose purchase "+supplier+" "+product+" 5";
        assertThat(search(url,client,text,"en")).contains("event:proposal","WAITING","event:done");
        assertThat(search(url,client,text,"en")).contains("event:proposal","WAITING");
        mvc.perform(get(url).header("Authorization","Bearer user1")).andExpect(jsonPath("$.content[1].proposal.status").value("WAITING"));
        verifyNoInteractions(provider);
        return jdbc.queryForObject("select id from ai_pending_actions",UUID.class);
    }

    @Test
    void twoConfirmationsCommitOnePurchaseAndOneAudit() throws Exception {
        var id = draft();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var barrier = new java.util.concurrent.CyclicBarrier(2);
            java.util.concurrent.Callable<String> confirm = () -> {
                barrier.await(5,TimeUnit.SECONDS);
                return actions.confirm(manager,id,costs).poNo();
            };
            var first = executor.submit(confirm);
            var second = executor.submit(confirm);
            assertThat(first.get()).isEqualTo("PO-TEST");
            assertThat(second.get()).isEqualTo("PO-TEST");
        }
        verify(purchases).create(argThat(r -> r.supplierPublicId().equals(supplier)
                && r.items().getFirst().quantity()==5 && r.items().getFirst().unitCost().equals(costs.getFirst().unitCost())),eq(1L));
        verify(audit).recordAiPurchase(1L,id,"PO-TEST");
        assertThat(jdbc.queryForObject("select count(*) from simulated_orders",Integer.class)).isOne();
        assertThat(actions.reject(manager,id).status()).isEqualTo(Proposals.Status.CONFIRMED);
    }

    @Test
    void auditFailureRollsBackTheOrderAndDecision() throws Exception {
        var id=draft();
        doThrow(new IllegalStateException("audit failed")).when(audit).recordAiPurchase(anyLong(),any(),anyString());
        assertThatThrownBy(() -> actions.confirm(manager,id,costs)).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("select count(*) from simulated_orders",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select status from ai_pending_actions",String.class)).isEqualTo("WAITING");
    }

    @Test
    void privateEndpointRejectsTamperingAndOtherOwners() throws Exception {
        var id=draft();
        var path="/api/chat/actions/"+id;
        role(2,Role.ADMIN);
        mvc.perform(post(path+"/reject").header("Authorization","Bearer user2")).andExpect(status().isNotFound());
        var body=mapper.createObjectNode();
        body.putArray("costs").addObject().put("productId",product.toString()).put("unitCost","2.50");
        body.put("quantity",500);
        mvc.perform(post(path+"/confirm").header("Authorization","Bearer user1").contentType("application/json")
                .content(body.toString())).andExpect(status().isBadRequest());
        body.remove("quantity");
        mvc.perform(post(path+"/confirm").header("Authorization","Bearer user1").contentType("application/json")
                .content(body.toString())).andExpect(status().isOk()).andExpect(jsonPath("$.poNo").value("PO-TEST"));
        assertThat(jdbc.queryForList("select content from chat_messages",String.class)).noneMatch(t -> t.contains("2.50"));
    }

    @Test
    void revokedRoleExpiryAndMismatchedProductCannotExecute() throws Exception {
        var id=draft();
        role(1,Role.STAFF);
        assertThatThrownBy(() -> actions.confirm(manager,id,costs)).isInstanceOf(com.psar.common.exception.ForbiddenException.class);
        role(1,Role.MANAGER);
        assertThatThrownBy(() -> actions.confirm(manager,id,List.of(new Proposals.Decisions.Cost(
                UUID.randomUUID(),java.math.BigDecimal.ONE)))).isInstanceOf(com.psar.common.exception.BadRequestException.class);
        jdbc.update("update ai_pending_actions set expires_at=current_timestamp");
        assertThat(actions.confirm(manager,id,costs).status()).isEqualTo(Proposals.Status.EXPIRED);
        verify(purchases,never()).create(any(),any());
    }

    @Test
    void competingRejectionAndConfirmationReturnTheSameTerminalDecision() throws Exception {
        var id = draft();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var barrier = new java.util.concurrent.CyclicBarrier(2);
            var a = executor.submit(() -> { barrier.await(5,TimeUnit.SECONDS); return actions.confirm(manager,id,costs); });
            var b = executor.submit(() -> { barrier.await(5,TimeUnit.SECONDS); return actions.reject(manager,id); });
            var result = a.get();
            assertThat(b.get().status()).isEqualTo(result.status());
            int expected = result.status()==Proposals.Status.CONFIRMED ? 1 : 0;
            verify(purchases,times(expected)).create(any(),eq(1L));
            verify(audit,times(expected)).recordAiPurchase(eq(1L),eq(id),anyString());
        }
    }

    @Test
    void inactiveProductsAndLateDemotionsBlockConfirmation() throws Exception {
        var id = draft();
        when(stock.product(product)).thenReturn(new com.psar.catalog.dto.response.ProductStockInfo(
                1L,product,"SKU","A",1,1,false));
        assertThatThrownBy(() -> actions.confirm(manager,id,costs)).isInstanceOf(ConflictException.class);
        when(lookup.lockActiveRole(1L)).thenReturn(Optional.of("STAFF"));
        assertThatThrownBy(() -> actions.confirm(manager,id,costs))
                .isInstanceOf(com.psar.common.exception.ForbiddenException.class);
        verify(purchases,never()).create(any(),any());
    }

    @Test
    void rejectedProposalIsTerminal() throws Exception {
        var id=draft();
        assertThat(actions.reject(manager,id).status()).isEqualTo(Proposals.Status.REJECTED);
        assertThat(actions.confirm(manager,id,costs).status()).isEqualTo(Proposals.Status.REJECTED);
        verify(purchases,never()).create(any(),any());
    }

    @Test
    void bilingualSearchUsesPublicFieldsAndReplaysWithoutRepeatingTheLookup() throws Exception {
        var row = new ProductResponse(UUID.randomUUID(),"rice","Sticky Rice","អង្ករដំណើប",
                new java.math.BigDecimal("4.20"),"bag",true,"hidden-image",null);
        when(products.searchPublic(any(),eq(0),eq(5))).thenReturn(new PageResponse<>(List.of(row),0,5,1,1));
        UUID chat = conversations.create(1).id();
        String url = BASE + "/" + chat + "/messages";
        UUID id = UUID.randomUUID();
        String answer = search(url,id,"Find products rice","en");
        assertThat(answer).contains("Sticky Rice","$4.20","in stock","event:done")
                .doesNotContain("hidden-image",row.publicId().toString());
        assertThat(search(url,id,"Find products rice","en")).contains("Sticky Rice");
        assertThat(search(url,UUID.randomUUID(),"ស្វែងរកទំនិញ អង្ករ","km"))
                .contains("អង្ករដំណើប","មានស្តុក");
        verify(products).searchPublic(new ProductService.PublicFilter(null,"rice",null,null,null,"NAME"),0,5);
        verify(products).searchPublic(new ProductService.PublicFilter(null,"អង្ករ",null,null,null,"NAME"),0,5);
        verifyNoMoreInteractions(products);
        assertThat(memory.prompt(reserve(chat,"hello","en"))).extracting(Message::getText)
                .noneMatch(t -> t.contains("$4.20"));
        verifyNoInteractions(provider,outbox);
    }

    @Test
    void catalogMissAndMissingTermCannotInventProducts() throws Exception {
        var url = create();
        assertThat(search(url,UUID.randomUUID(),"Search products","en")).contains("Enter a product name");
        verifyNoInteractions(products);
        when(products.searchPublic(any(),eq(0),eq(5))).thenReturn(new PageResponse<>(List.of(),0,5,0,0));
        assertThat(search(url,UUID.randomUUID(),"Search products missing","en")).contains("No matching products");
        verifyNoInteractions(provider);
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
    void providerRateLimitIsAnErrorAndNeverAnAbstention() throws Exception {
        doThrow(new org.springframework.web.client.HttpClientErrorException(
                org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, "private provider detail"))
                .when(provider).stream(anyList(),any());
        var url=create();
        assertThat(wire(send(url,UUID.randomUUID(),"en"))).contains("event:error","AI_UNAVAILABLE")
                .doesNotContain("event:done","private provider detail","could not verify");
        mvc.perform(get(url).header("Authorization","Bearer user1"))
                .andExpect(jsonPath("$.content[1].status").value("FAILED"))
                .andExpect(jsonPath("$.content[1].text").value(""));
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
            call.<Consumer<String>>getArgument(1).accept("first. dangling");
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
        mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(id, "បង្វិលទំនិញ", "en"))))
                .andExpect(status().isConflict());
        String cancel = url + "/" + id + "/stream";
        mvc.perform(delete(cancel).header("Authorization", "Bearer user2")).andExpect(status().isNotFound());
        mvc.perform(delete(cancel).header("Authorization", "Bearer user1")).andExpect(status().isNoContent());
        assertThat(interrupted.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(wire(result)).contains("first.").doesNotContain("dangling", "event:done");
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
            delta.accept("allowed ".repeat(60) + "text.");
            delta.accept("overflow ".repeat(60));
            return null;
        }).when(provider).stream(anyList(), any());
        assertThat(wire(send(url, UUID.randomUUID(), "en")))
                .contains("allowed", "AI_OUTPUT_INCOMPLETE").doesNotContain("overflow", "event:done");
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

    @Test
    void fiveSendsReplayOneAnswerAndRejectChangedInputOrRole() throws Exception {
        String url = create();
        var id = UUID.randomUUID();
        doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("saved reply");
            return null;
        }).when(provider).stream(anyList(), any());
        for (int i = 0; i < 5; i++) {
            assertThat(wire(send(url, id, "km"))).containsSubsequence("event:start", "saved reply", "event:done");
        }
        for (var changed : List.of(new SendMessage(id, "changed", "km"),
                new SendMessage(id, "បង្វិលទំនិញ", "en"))) {
            mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                    .content(mapper.writeValueAsBytes(changed))).andExpect(status().isConflict());
        }
        when(lookup.activeRole(1)).thenReturn(Optional.of("STAFF"));
        mvc.perform(post(url).header("Authorization", "Bearer user1").contentType("application/json")
                .content(mapper.writeValueAsBytes(new SendMessage(id, "បង្វិលទំនិញ", "km"))))
                .andExpect(status().isNotFound());
        verify(provider, times(1)).stream(anyList(), any());
        assertThat(jdbc.queryForObject("select count(*) from chat_messages", Long.class)).isEqualTo(2);
    }

    @Test
    void failedTurnRetriesWithoutReadingLaterMessages() throws Exception {
        var url = create();
        var id = UUID.randomUUID();
        doThrow(new IllegalStateException("provider down")).doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("retried");
            return null;
        }).when(provider).stream(anyList(), any());
        assertThat(wire(send(url, id, "km"))).contains("event:error");
        pair("CUSTOMER", "later question", "later answer", "COMPLETED");
        assertThat(wire(send(url, id, "km"))).contains("retried", "event:done");
        verify(provider, times(2)).stream(argThat(messages -> messages.size() == 2), any());
        assertThat(jdbc.queryForObject("select attempt from chat_messages where client_message_id=? and role='ASSISTANT'",
                Long.class, id)).isEqualTo(2);
    }

    private TurnBudget budget() {
        return new TurnBudget(Duration.ofSeconds(10), System::nanoTime);
    }

    @Test
    void recoveryOnlyReclaimsExpiredAttemptsAndFencesLateWrites() {
        var chat = conversations.create(1);
        var id = UUID.randomUUID();
        var request = new SendMessage(id, "  Cafe\u0301  ", "en");
        var first = (ConversationService.Turn) conversations.reserve(1, chat.id(), request, budget());
        recovery.recoverStale();
        assertThat(jdbc.queryForObject("select status from chat_messages where id=?", String.class, first.replyId()))
                .isEqualTo("STREAMING");
        jdbc.update("update chat_messages set attempt_started_at=? where id=?",
                java.time.OffsetDateTime.now().minusMinutes(5), first.replyId());
        recovery.recoverStale();
        assertThat(jdbc.queryForObject("select status from chat_messages where id=?", String.class, first.replyId()))
                .isEqualTo("INTERRUPTED");
        var retry = (ConversationService.Turn) conversations.reserve(1, chat.id(), new SendMessage(id, "Café", "en"), budget());
        assertThat(retry.replyId()).isEqualTo(first.replyId());
        assertThat(retry.attempt()).isEqualTo(2);
        assertThat(conversations.complete(first, "stale", budget())).isFalse();
        conversations.stop(first, true);
        recovery.recoverStale();
        assertThat(conversations.complete(retry, "new answer", budget())).isTrue();
        assertThat(jdbc.queryForObject("select content from chat_messages where id=?", String.class, first.replyId()))
                .isEqualTo("new answer");
    }

    @Test
    void simultaneousRetriesHaveOneWinner() throws Exception {
        var chat = conversations.create(1);
        var request = new SendMessage(UUID.randomUUID(), "retry", "en");
        var first = (ConversationService.Turn) conversations.reserve(1, chat.id(), request, budget());
        conversations.stop(first, true);
        var ready = new CountDownLatch(2);
        java.util.concurrent.Callable<Boolean> claim = () -> {
            ready.countDown();
            if (!ready.await(3, TimeUnit.SECONDS)) throw new AssertionError("second tab unavailable");
            try {
                return conversations.reserve(1, chat.id(), request, budget()) instanceof ConversationService.Turn;
            } catch (ConflictException busy) {
                return false;
            }
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = executor.submit(claim);
            var two = executor.submit(claim);
            assertThat(List.of(one.get(), two.get())).containsExactlyInAnyOrder(true, false);
        }
        assertThat(jdbc.queryForObject("select attempt from chat_messages where status='STREAMING'", Long.class))
                .isEqualTo(2);
    }

    @Test
    void clientDisconnectAllowsSameIdRetryWithNoPartialReply() throws Exception {
        var started = new CountDownLatch(1);
        var interrupted = new CountDownLatch(1);
        doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("partial");
            started.countDown();
            try {
                Thread.sleep(10000);
            } catch (InterruptedException expected) {
                interrupted.countDown();
            }
            return null;
        }).doAnswer(call -> {
            call.<Consumer<String>>getArgument(1).accept("fresh");
            return null;
        }).when(provider).stream(anyList(), any());
        String url = create();
        var id = UUID.randomUUID();
        var result = send(url, id, "en");
        assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
        var async = (org.springframework.mock.web.MockAsyncContext) result.getRequest().getAsyncContext();
        var error = new jakarta.servlet.AsyncEvent(async, new IOException("client disconnected"));
        for (var listener : List.copyOf(async.getListeners())) listener.onError(error);
        assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
        assertThat(wire(send(url, id, "en"))).contains("fresh", "event:done").doesNotContain("partial");
        assertThat(jdbc.queryForList("select content from chat_messages order by position", String.class))
                .containsExactly("បង្វិលទំនិញ", "fresh");
    }

    private java.util.Map<String,String> sessionCache() {
        var values = new java.util.HashMap<String,String>();
        when(cache.get(anyString())).thenAnswer(i -> values.get(i.getArgument(0)));
        when(cache.getSessions(anyList())).thenAnswer(i ->
                i.<List<String>>getArgument(0).stream().map(values::get).toList());
        when(cache.replace(anyString(),nullable(String.class),nullable(String.class))).thenAnswer(i -> {
            String key = i.getArgument(0), previous = i.getArgument(1), value = i.getArgument(2);
            if (!java.util.Objects.equals(values.get(key), previous)) return false;
            if (value == null) values.remove(key);
            else values.put(key, value);
            return true;
        });
        return values;
    }

    private ConversationService.Turn reserve(UUID chat, String text, String language) {
        return (ConversationService.Turn) conversations.reserve(1,chat,
                new SendMessage(UUID.randomUUID(),text,language),budget());
    }

    @Test
    void sessionResumesAcrossLanguagesAndOnlyAfterCommit() throws Exception {
        var values = sessionCache();
        var chat = conversations.create(1).id();
        String key = "psar:ai:state:1:CUSTOMER:" + chat;
        var first = reserve(chat,"កុំព្យូទ័រយួរដៃ Java private details","km");
        memory.prompt(first);
        assertThat(values).isEmpty();
        assertThat(conversations.complete(first,"Budget?",budget())).isTrue();
        String waiting = values.get(key);
        assertThat(waiting).contains("WAITING_FOR_USER","COLLECT_BUDGET","Java development","km")
                .doesNotContain("private details","Budget?");
        var next = reserve(chat,"800","en");
        assertThat(memory.prompt(next)).extracting(Message::getText)
                .anyMatch(text -> text.contains("READY_TO_SEARCH for Java development USD 800"));
        assertThat(values.get(key)).isEqualTo(waiting);
        conversations.complete(next,"OK",budget());
        var state = mapper.readTree(values.get(key));
        assertThat(state.path("revision").asLong()).isEqualTo(2);
        assertThat(state.path("lastCommittedTurn").asText()).isEqualTo(next.clientMessageId().toString());
        assertThat(state.path("language").asText()).isEqualTo("en");
        assertThat(state.path("slots").path("budgetUsd").asInt()).isEqualTo(800);
        assertThat(cache.replace(key,waiting,null)).isFalse();
        var cancel = reserve(chat,"cancel","en");
        conversations.complete(cancel,"OK",budget());
        assertThat(values).isEmpty();
    }

    @Test
    void incompatibleWorkflowAndChangedRoleCannotResumeBudget() {
        var values = sessionCache();
        var chat = conversations.create(1).id();
        String key = "psar:ai:state:1:CUSTOMER:" + chat;
        conversations.complete(reserve(chat,"laptop","en"),"Budget?",budget());
        values.compute(key,(k,v) -> v.replace("product-search-v2","old-workflow"));
        var amount = reserve(chat,"800","en");
        assertThat(memory.prompt(amount)).extracting(Message::getText)
                .anyMatch(text -> text.contains("No active search"));
        assertThat(values).doesNotContainKey(key);
        conversations.complete(amount,"Clarify",budget());
        conversations.complete(reserve(chat,"laptop","en"),"Budget?",budget());
        when(lookup.activeRole(1L)).thenReturn(Optional.of("STAFF"));
        var staff = reserve(chat,"900","en");
        assertThat(memory.prompt(staff)).extracting(Message::getText)
                .noneMatch(text -> text.contains("READY_TO_SEARCH"));
        assertThat(values).doesNotContainKey(key);
    }

    @Test
    void missingSessionChecksOnlyLiveOwnedProposalsWithoutExecutingAnything() {
        when(lookup.activeRole(1L)).thenReturn(Optional.of("MANAGER"));
        var chat = conversations.create(1).id();
        var turn = reserve(chat,"continue","en");
        String insert = """
                insert into ai_pending_actions(conversation_id,user_id,action_type,status,expires_at) values (?,?,'CREATE_PURCHASE_ORDER','WAITING',?)
                """;
        var now = java.time.OffsetDateTime.now();
        jdbc.update(insert,chat,2,now.plusHours(1));
        jdbc.update(insert,chat,1,now.minusHours(1));
        jdbc.update(insert,UUID.randomUUID(),1,now.plusHours(1));
        assertThat(memory.prompt(turn)).extracting(Message::getText)
                .noneMatch(text -> text.contains("awaits explicit confirmation"));
        jdbc.update(insert,chat,1,now.plusHours(1));
        for (int i=0; i<2; i++) {
            assertThat(memory.prompt(turn)).extracting(Message::getText)
                    .anyMatch(text -> text.contains("awaits explicit confirmation"));
        }
        assertThat(jdbc.queryForList("select status from ai_pending_actions",String.class))
                .hasSize(4).containsOnly("WAITING");
        verifyNoInteractions(outbox);
    }

    @Test
    void onlyCommittedRepliesAdvanceCachedHistory() throws Exception {
        var chat = conversations.create(1);
        var prefix = "psar:ai:history:1:CUSTOMER:" + chat.id() + ":";
        var values = new java.util.HashMap<String,String>();
        when(cache.get(anyString())).thenAnswer(i -> values.get(i.getArgument(0)));
        doAnswer(i -> values.put(i.getArgument(0),i.getArgument(1))).when(cache).put(anyString(),anyString());
        doAnswer(i -> values.remove(i.getArgument(0))).when(cache).delete(anyString());
        for (int i = 1; i <= 3; i++) {
            var turn = (ConversationService.Turn) conversations.reserve(1,chat.id(),
                    new SendMessage(UUID.randomUUID(),"q"+i,"en"),budget());
            memory.prompt(turn);
            assertThat(conversations.complete(turn,"a"+i,budget())).isTrue();
            assertThat(values).doesNotContainKey(prefix+(i-1)).containsKey(prefix+i);
        }
        var pairs = mapper.readTree(values.get(prefix+"3")).path("pairs");
        assertThat(pairs.size()).isEqualTo(2);
        assertThat(pairs.get(0).path("answer").asText()).isEqualTo("a3");
        assertThat(pairs.get(1).path("answer").asText()).isEqualTo("a2");
        var interrupted = (ConversationService.Turn) conversations.reserve(1,chat.id(),
                new SendMessage(UUID.randomUUID(),"unfinished","en"),budget());
        conversations.stop(interrupted,false);
        assertThat(values).doesNotContainKey(prefix+"4");
        assertThat(values.get(prefix+"3")).doesNotContain("unfinished");
    }

    @Test
    void semanticMemoryIsLocalScopedAndRevocable() throws Exception {
        String path = "/api/chat/memory";
        String owner = "Bearer user1";
        mvc.perform(get(path + "/consent")).andExpect(status().isUnauthorized());
        mvc.perform(put(path + "/consent").header("Authorization",owner).contentType("application/json")
                .content("{\"enabled\":true}")).andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(true));
        var chat = conversations.create(1);
        var request = new SendMessage(UUID.randomUUID(),"remember brand Lenovo","en");
        var turn = (ConversationService.Turn) conversations.reserve(1,chat.id(),request,budget());
        assertThat(conversations.complete(turn,"OK",budget())).isTrue();
        assertThat(conversations.reserve(1,chat.id(),request,budget())).isInstanceOf(ConversationService.Replay.class);
        verifyNoInteractions(outbox);
        var id = jdbc.queryForObject("select id from ai_memory_items",UUID.class);
        assertThat(jdbc.queryForObject("select value_text from ai_memory_items",String.class)).isNull();
        var data = mapper.readTree(jdbc.queryForObject("select semantic_data from ai_memory_items",String.class));
        assertThat(data.path("key").asText()).isEqualTo("preferred_brand");
        assertThat(data.path("value").asText()).isEqualTo("Lenovo");
        var second = conversations.create(1);
        var followup = (ConversationService.Turn) conversations.reserve(1,second.id(),
                new SendMessage(UUID.randomUUID(),"new computer","en"),budget());
        assertThat(memory.prompt(followup)).extracting(Message::getText).anyMatch(text -> text.contains("Lenovo"));
        mvc.perform(get(path + "/items").header("Authorization",owner))
                .andExpect(jsonPath("$.content[0].value").value("Lenovo"));
        mvc.perform(delete(path + "/items/" + id).header("Authorization","Bearer user2"))
                .andExpect(status().isNotFound());
        mvc.perform(patch(path + "/items/" + id).header("Authorization",owner).contentType("application/json")
                .content("{\"value\":\"Dell\",\"revision\":1}")).andExpect(status().isNoContent());
        mvc.perform(patch(path + "/items/" + id).header("Authorization",owner).contentType("application/json")
                .content("{\"value\":\"Apple\",\"revision\":1}")).andExpect(status().isConflict());
        mvc.perform(get(path + "/items").header("Authorization",owner))
                .andExpect(jsonPath("$.content[0].value").value("Dell"));
        mvc.perform(put(path + "/consent").header("Authorization",owner).contentType("application/json")
                .content("{\"enabled\":false}")).andExpect(status().isOk());
        mvc.perform(get(path + "/items").header("Authorization",owner))
                .andExpect(jsonPath("$.totalElements").value(0));
        verifyNoInteractions(outbox);
        assertThat(jdbc.queryForObject("select semantic_data from ai_memory_items",String.class)).isNull();
        assertThat(jdbc.queryForObject("select count(*) from ai_memory_jobs",Long.class)).isZero();
        assertThat(memory.prompt(followup)).extracting(Message::getText)
                .noneMatch(text -> text.contains("Lenovo") || text.contains("Dell"));
    }

    @Test
    void semanticRecallAndReplacementWorkWithMessagingDisabled() {
        org.springframework.test.util.ReflectionTestUtils.setField(policy, "messaging", false);
        try {
            policy.consent(1,true);
            var chat = conversations.create(1);
            for (String brand : java.util.List.of("Lenovo", "Dell")) {
                var turn = (ConversationService.Turn) conversations.reserve(1,chat.id(),
                        new SendMessage(UUID.randomUUID(),"ចងចាំម៉ាក " + brand,"km"),budget());
                assertThat(conversations.complete(turn,"OK",budget())).isTrue();
            }
            var next = (ConversationService.Turn) conversations.reserve(1,conversations.create(1).id(),
                    new SendMessage(UUID.randomUUID(),"new computer","en"),budget());
            assertThat(memory.prompt(next)).extracting(Message::getText)
                    .anyMatch(text -> text.contains("Dell")).noneMatch(text -> text.contains("Lenovo"));
            assertThat(jdbc.queryForObject("select revision from ai_memory_items",Long.class)).isEqualTo(2);
            policy.forgetAll(1);
            assertThat(jdbc.queryForObject("select semantic_data from ai_memory_items",String.class)).isNull();
            verifyNoInteractions(outbox,stores);
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(policy, "messaging", true);
        }
    }

    @Test
    void ownedDeletionScrubsJsonAndDoesNotRevokeOtherConsent() throws Exception {
        policy.consent(1,true);
        conversations.complete(reserve(conversations.create(1).id(),"remember brand Acer","en"),"OK",budget());
        var id = jdbc.queryForObject("select id from ai_memory_items",UUID.class);
        mvc.perform(delete("/api/chat/memory/items/"+id).header("Authorization","Bearer user1"))
                .andExpect(status().isNoContent());
        assertThat(jdbc.queryForObject("select deleted and semantic_data is null from ai_memory_items",
                Boolean.class)).isTrue();
        assertThat(policy.consent(1).enabled()).isTrue();
        verifyNoInteractions(outbox);
    }

    @Test
    void oneTurnBrandOverrideDoesNotReplaceTheSavedPreference() {
        policy.consent(1,true);
        conversations.complete(reserve(conversations.create(1).id(),"remember brand Lenovo","en"),"Saved",budget());
        var override = reserve(conversations.create(1).id(),"Only Dell today","en");
        assertThat(memory.prompt(override)).extracting(Message::getText)
                .noneMatch(text -> text.contains("Lenovo"));
        conversations.complete(override,"Dell",budget());
        var next = reserve(conversations.create(1).id(),"What do I prefer?","en");
        assertThat(memory.prompt(next)).extracting(Message::getText)
                .anyMatch(text -> text.contains("Preferred brand: Lenovo"));
        jdbc.update("update ai_memory_consent set expires_at=current_timestamp");
        assertThat(memory.prompt(next)).extracting(Message::getText)
                .noneMatch(text -> text.contains("Lenovo"));
        policy.purgeExpired();
        assertThat(jdbc.queryForObject("select semantic_data from ai_memory_items",String.class)).isNull();
    }

    @Test
    void forgetAllWhileBrokerIsOfflineMakesDelayedJobsInert() throws Exception {
        when(stores.episodesEnabled()).thenReturn(true);
        policy.consent(1,true);
        var turn = reserve(conversations.create(1).id(),"Java laptop private details","en");
        conversations.complete(turn,"OK",budget());
        long job = jdbc.queryForObject("select id from ai_memory_jobs",Long.class);
        verify(outbox).publish(new com.psar.messaging.event.DomainEvent(
                com.psar.messaging.event.Route.MEMORY_EXTRACT,
                new com.psar.messaging.event.DomainEvent.MemoryJob(job)));
        mvc.perform(delete("/api/chat/memory/items").header("Authorization","Bearer user1"))
                .andExpect(status().isNoContent());
        var worker = new MemoryWorker(jdbc,stores,policy,actors,mapper);
        worker.process(job);
        worker.process(job);
        assertThat(jdbc.queryForObject("select value_text from ai_memory_items",String.class)).isNull();
        assertThat(jdbc.queryForObject("select count(*) from ai_episodic_memories",Long.class)).isZero();
        verify(stores,times(1)).episodesEnabled();
    }

    @Test
    void noEpisodeWithoutConsentAndExpiryBlocksDelivery() {
        when(stores.episodesEnabled()).thenReturn(true);
        var chat = conversations.create(1);
        var first = (ConversationService.Turn) conversations.reserve(1,chat.id(),
                new SendMessage(UUID.randomUUID(),"Java laptop","en"),budget());
        conversations.complete(first,"OK",budget());
        verifyNoInteractions(outbox);
        policy.consent(1,true);
        var next = (ConversationService.Turn) conversations.reserve(1,chat.id(),
                new SendMessage(UUID.randomUUID(),"Java laptop","en"),budget());
        conversations.complete(next,"OK",budget());
        assertThat(jdbc.queryForObject("select value_text from ai_memory_items",String.class))
                .isEqualTo("Searched for a laptop for Java development");
        jdbc.update("update ai_memory_consent set expires_at=current_timestamp");
        assertThat(policy.consent(1).enabled()).isFalse();
        var worker = new MemoryWorker(jdbc,stores,policy,actors,mapper);
        worker.process(jdbc.queryForObject("select id from ai_memory_jobs", Long.class));
        assertThat(policy.items(1,org.springframework.data.domain.PageRequest.of(0,5)).totalElements()).isZero();
        assertThat(jdbc.queryForObject("select count(*) from ai_episodic_memories",Long.class)).isZero();
    }
}
