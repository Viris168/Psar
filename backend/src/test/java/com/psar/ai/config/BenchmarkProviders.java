package com.psar.ai.config;

import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;
import com.psar.ai.service.chat.ChatProvider;
import org.springframework.ai.chat.model.*;
import reactor.core.publisher.Flux;
import org.springframework.ai.chat.prompt.Prompt;

/** Run the isolated policy evaluation through the application's provider and client lifecycle. */
public final class BenchmarkProviders {
    private BenchmarkProviders() {}

    // Observe the real stream before ChatClient converts responses to text.
    public static ChatProvider measured(AnnotationConfigApplicationContext context, Map<String,Object> metrics) {
        var delegate=context.getBean(ChatModel.class);
        ChatModel measured=new ChatModel() {
            public ChatResponse call(Prompt prompt) { return delegate.call(prompt); }
            public Flux<ChatResponse> stream(Prompt prompt) {
                metrics.put("calls",1);
                long start=System.nanoTime();
                return delegate.stream(prompt).doOnNext(response->{
                    var usage=response.getMetadata().getUsage();
                    if (usage!=null && usage.getTotalTokens()!=null && usage.getTotalTokens()>0) {
                        metrics.put("input",usage.getPromptTokens());
                        metrics.put("output",usage.getCompletionTokens());
                        metrics.put("total",usage.getTotalTokens());
                    }
                }).doOnComplete(()->metrics.put("geminiUs",(System.nanoTime()-start)/1000));
            }
        };
        return new ChatProviderConfig().chatProvider(measured,context.getBean(AiProperties.class));
    }

    public static AnnotationConfigApplicationContext open(AiProperties settings) {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("benchmark",
                Map.of("app.ai.enabled", "true", "app.ai.provider", "gemini")));
        context.registerBean(AiProperties.class, () -> settings);
        context.register(ChatProviderConfig.class);
        context.refresh();
        return context;
    }
}
