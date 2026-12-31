package com.psar.ai.service.cost;
import com.psar.ai.service.chat.*;

import com.psar.ai.config.AiProperties;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.memory.ChatMemory;
import com.psar.ai.service.tool.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class BoundedChatTest {
    @RestController
    record Endpoint(ChatStreamService service, UUID id, SendMessage request) {
        @GetMapping("/probe") public SseEmitter reply() { return service.stream(1,id,request); }
    }

    private String stream(String question, String lang, int cap, boolean success, String... chunks) throws Exception {
        var ai = new AiProperties(true, AiProperties.Provider.DEEPSEEK,null,"fixture","model","embed",null,
                Duration.ofSeconds(10),1024,1000,20,1,1,6,8192,2,1);
        var settings = new CostSettings(false,true,0,0,0,BigDecimal.ZERO,BigDecimal.ZERO,
                BigDecimal.ZERO,false,0,"","","",true,cap!=1024,32,200,500,1000);
        var costs = new CostLedger(ai,settings,mock(JdbcTemplate.class),mock(PlatformTransactionManager.class));
        var chat = mock(ConversationService.class);
        var id = UUID.randomUUID();
        var request = new SendMessage(UUID.randomUUID(),question,lang);
        var turn = new ConversationService.Turn(new Actor(1,Actor.Role.CUSTOMER),id,request.clientMessageId(),
                UUID.randomUUID(),1,ChatMemory.prepare(question,lang,8192));
        when(chat.reserve(eq(1L),eq(id),eq(request),any())).thenReturn(turn);
        when(chat.complete(eq(turn),anyString(),any(),isNull())).thenReturn(true);
        var memory = mock(ChatMemory.class);
        var user = new UserMessage(question);
        when(memory.prompt(turn)).thenReturn(List.of(new SystemMessage(turn.input().system()), user));
        ChatProvider provider = (messages,delta) -> {
            assertThat(messages.getLast()).isSameAs(user);
            if ("km".equals(lang) && (cap == 200 || cap == 500)) {
                assertThat(messages.getFirst().getText()).startsWith(turn.input().system())
                        .contains("under 50 characters", cap == 200 ? "essential qualifications" : "one per option");
            }
            assertThat(CostLedger.maxOutputTokens()).isEqualTo(cap);
            for (var chunk:chunks) delta.accept(chunk);
        };
        ObjectProvider<ChatProvider> providers = mock(ObjectProvider.class);
        when(providers.getIfAvailable()).thenReturn(provider);
        var service = new ChatStreamService(chat,memory,ai,providers,null,null,mock(ObjectProvider.class),costs);
        var result = standaloneSetup(new Endpoint(service,id,request)).build().perform(get("/probe")).andReturn();
        result.getAsyncResult(12000);
        var events = result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        if (success) {
            assertThat(events).contains("event:done").doesNotContain("event:error");
            verify(chat).complete(eq(turn),eq(String.join("",chunks)),any(),isNull());
        } else {
            assertThat(events).contains("AI_OUTPUT_INCOMPLETE").doesNotContain("event:done");
            verify(chat,never()).complete(any(),anyString(),any(),any());
            verify(chat).stop(turn,true);
        }
        return events;
    }

    @Test void baselineAndComplexDoNotExposePartialTails() throws Exception {
        for (int limit : new int[]{1024,1000}) {
            var question = limit == 1024 ? "Compare switches and buttons." : "Give a detailed report.";
            String events = stream(question,"en",limit,false,"Complete sentence. Unfin","ished",
                    " excess".repeat(limit));
            assertThat(events).contains("Complete sentence.").doesNotContain("Unfin","ished","excess");
        }
    }

    @Test void archivedM022() throws Exception {
        String question = "តើពាក្យ refurbished មានន័យដូចម្តេច?";
        String fragment = "ពាក្យ **refurbished** មានន័យថា **ទំនិញដែលបានកែច្នៃ/ជួសជុលឡើងវិញ** ឲ្យមានគុណភាពដូចថ្មី ឬជិតដូចថ្មី។  \nជាធម្មតា គេប្រើពាក្យនេះចំពោះគ្រឿងអេឡិចត";
        assertThat(TurnBudget.tokens(fragment)).isEqualTo(200);
        int end = fragment.lastIndexOf('។')+1;
        String continuation = "បន្ថែម។";
        for (var chunks : new String[][]{{fragment, continuation}, {fragment+continuation},
                {fragment.substring(0,end-1),fragment.substring(end-1),continuation}}) {
            var events = stream(question,"km",200,false,chunks);
            assertThat(events).contains(fragment.substring(0,fragment.indexOf('។')+1))
                    .doesNotContain(fragment.substring(end).strip(), continuation);
        }
    }

    @Test void archivedMT03() throws Exception {
        String question = "ប្រៀបធៀប RiverKite Air និង RiverKite Max តាមតម្លៃ។";
        String fragment = "ខ្ញុំមិនអាចប្រៀបធៀបតម្លៃរវាង RiverKite Air និង RiverKite Max បានទេ ព្រោះខ្ញុំមិនមានទិន្នន័យតម្លៃផ្លូវការ ឬទិន្នន័យស្តុកពី PSAR ដោយផ្ទាល់។\n\nខ្ញុំមិនអាចបញ្ជាក់ថាម៉ូដែលទាំងពីរនេះមានលក់ ឬមានតម្លៃប៉ុន្មាននៅ PSAR ទេ។\n\nប្រសិនបើអ្នកចង់បានការប្រៀបធៀបតាមតម្លៃ សូមពិនិត្យដោយផ្ទាល់លើគេហទំព័រ ឬកម្មវិធីរបស់ PSAR ដើម្បីទទួលបានតម្លៃ និងស្ថានភាពស្តុកត្រឹមត";
        assertThat(TurnBudget.tokens(fragment)).isEqualTo(498);
        int end = fragment.lastIndexOf('។')+1;
        String continuation = "បន្ថែម។";
        for (var chunks : new String[][]{{fragment, continuation}, {fragment+continuation},
                {fragment.substring(0,end-1),fragment.substring(end-1),continuation}}) {
            var events = stream(question,"km",500,false,chunks);
            assertThat(events).contains(fragment.substring(0,fragment.indexOf('។')+1))
                    .doesNotContain(fragment.substring(end).strip(), continuation);
        }
    }

    @Test void conciseKhmerDefinitionWithoutQualityGuarantee() throws Exception {
        String explanation = "ទំនិញដែលបានប្រើ ឬប្រគល់វិញ ហើយបានពិនិត្យ និងជួសជុលតាមតម្រូវការ។";
        assertThat(stream("តើពាក្យ refurbished មានន័យដូចម្តេច?", "km", 200, true,
                explanation.substring(0,1), explanation.substring(1))).contains(explanation);
    }

    @Test void unpunctuatedRepliesOnlyFlushOnNormalFinish() throws Exception {
        for (int limit : new int[]{200,500}) {
            String question = limit == 200 ? "What does storage mean?" : "Compare RAM and storage";
            for (int n : new int[]{limit-1,limit,limit+1}) {
                String text = " word".repeat(n);
                assertThat(TurnBudget.tokens(text)).isEqualTo(n);
                var events = stream(question,"en",limit,n<=limit,text);
                if (n>limit) assertThat(events).doesNotContain("event:delta");
            }
        }
    }
}
