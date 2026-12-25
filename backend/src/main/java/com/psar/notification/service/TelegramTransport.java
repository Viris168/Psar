package com.psar.notification.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.psar.messaging.jobs.QueuedJobs;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.util.Map;

@QueuedJobs
public class TelegramTransport {
    private final TelegramSettings settings;
    private final RestClient client;

    public TelegramTransport(TelegramSettings settings) {
        this.settings = settings;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(5000);
        client = RestClient.builder().requestFactory(factory).baseUrl("https://api.telegram.org").build();
    }

    public boolean send(String chat, String text) {
        JsonNode response = client.post().uri("/bot{token}/sendMessage", settings.getBotToken())
                .body(Map.of("chat_id", chat, "text", text)).retrieve().body(JsonNode.class);
        return response != null && response.path("ok").asBoolean(false);
    }
}
