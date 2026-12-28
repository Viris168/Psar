package com.psar.ai.config;

import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;

/** Run the isolated policy evaluation through the application's provider and client lifecycle. */
public final class BenchmarkProviders {
    private BenchmarkProviders() {}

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
