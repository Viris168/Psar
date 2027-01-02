package com.psar.ai.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.psar.ai.service.cost.CostLedger;
import com.psar.ai.service.chat.OutputBudget;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.http.client.reactive.JdkClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** PSAR sends text only. Tool authorization and execution stay in the existing store services. */
final class DeepSeekChatModel implements ChatModel {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ParameterizedTypeReference<ServerSentEvent<String>> SSE = new ParameterizedTypeReference<>() {};
    private final AiProperties settings;
    private final Function<Map<String, Object>, Flux<String>> transport;

    DeepSeekChatModel(AiProperties settings, URI endpoint) {
        this(settings, networkTransport(settings, endpoint));
    }

    // A package-private transport seam lets tests exercise the exact production
    // frame handling and dispatcher without localhost sockets or provider traffic.
    DeepSeekChatModel(AiProperties settings, Function<Map<String, Object>, Flux<String>> transport) {
        this.settings = settings;
        this.transport = transport;
    }

    private static Function<Map<String, Object>, Flux<String>> networkTransport(AiProperties settings, URI endpoint) {
        // One immutable client per model bean, with reusable HTTP connections.
        var http = HttpClient.newBuilder().connectTimeout(settings.timeout())
                .followRedirects(HttpClient.Redirect.NEVER).build();
        var client = WebClient.builder().clientConnector(new JdkClientHttpConnector(http))
                .defaultHeaders(h -> h.setBearerAuth(settings.deepseekApiKey())).build();
        return request -> client.post().uri(endpoint).contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM).bodyValue(request).retrieve()
                .onStatus(status -> !status.is2xxSuccessful(), response -> response.releaseBody().thenReturn(
                        WebClientResponseException.create(response.statusCode().value(), "DeepSeek request failed",
                                response.headers().asHttpHeaders(), new byte[0], null)))
                .bodyToFlux(SSE).filter(event -> event.data() != null)
                .map(ServerSentEvent::data);
    }

    @Override public ChatResponse call(Prompt prompt) {
        var text = new StringBuilder();
        var last = stream(prompt).doOnNext(frame -> text.append(frame.getResult().getOutput().getText()))
                .blockLast(settings.timeout());
        if (last == null) throw invalid();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(text.toString()))), last.getMetadata());
    }

    @Override public Flux<ChatResponse> stream(Prompt prompt) {
        String model = prompt.getOptions() == null ? null : prompt.getOptions().getModel();
        Integer requested = prompt.getOptions() == null ? null : prompt.getOptions().getMaxTokens();
        if (requested != null && requested < 1) throw new IllegalArgumentException("Invalid output token limit");
        int limit = requested == null ? settings.maxOutputTokens() : Math.min(requested, settings.maxOutputTokens());
        var messages = prompt.getInstructions().stream().map(message -> Map.of(
                "role", switch (message.getMessageType()) {
                    case SYSTEM -> "system";
                    case USER -> "user";
                    case ASSISTANT -> "assistant";
                    default -> throw new IllegalArgumentException("Unsupported chat message role");
                }, "content", message.getText())).toList();
        Map<String, Object> request = Map.of("model", model == null ? settings.chatModel() : model,
                "messages", messages, "stream", true, "stream_options", Map.of("include_usage", true),
                "max_tokens", limit, "thinking", Map.of("type", "disabled"));
        boolean selector = CostLedger.policySelector();
        return Flux.defer(() -> {
            var reader = new Frames();
            reader.selector = selector;
            return transport.apply(request).filter(data -> !data.isBlank()).takeUntil("[DONE]"::equals)
                    // Decode synchronously: there is no per-frame asynchronous work
                    // to await. Keep only text/usage events in the downstream queue.
                    .mapNotNull(reader::read)
                    .concatWith(Mono.defer(() -> reader.done ? Mono.empty() : Mono.error(invalid())))
                    .timeout(settings.timeout());
        });
    }

    private static IllegalStateException invalid() {
        return new IllegalStateException("Invalid or incomplete DeepSeek stream");
    }

    private static final class Frames {
        private boolean selector;
        private boolean stopped, done, hasText, limited, usageSeen;
        ChatResponse read(String data) {
            if ("[DONE]".equals(data)) {
                if (!stopped || (!hasText && !selector)) throw invalid();
                // Length can be followed by a separate usage frame. Drain this same
                // response until the terminal marker, then fail the answer exactly once.
                if (limited) throw usageSeen ? OutputBudget.Incomplete.afterProviderDone()
                        : new OutputBudget.Incomplete();
                done = true;
                return null;
            }
            JsonNode frame;
            try { frame = JSON.readTree(data); }
            catch (java.io.IOException malformed) { throw invalid(); }
            if (frame == null || frame.hasNonNull("error")) throw invalid();
            var choices = frame.path("choices");
            var usage = frame.path("usage");
            if (!choices.isArray() || choices.size() > 1 || (choices.isEmpty() && !usage.isObject())) throw invalid();
            var choice = choices.path(0);
            if (stopped && !choices.isEmpty()) throw invalid();
            if (choice.hasNonNull("finish_reason")) {
                limited = "length".equals(choice.path("finish_reason").asText());
                if (!"stop".equals(choice.path("finish_reason").asText()) && !limited) throw invalid();
                stopped = true;
            }
            // Do not expose provider reasoning, metadata or tool-call arguments as assistant content.
            var content = choice.path("delta").path("content");
            if (!content.isMissingNode() && !content.isNull() && !content.isTextual()) throw invalid();
            String text = content.asText("");
            hasText |= !text.isBlank();
            if (text.isEmpty() && !usage.isObject()) return null;
            var metadata = ChatResponseMetadata.builder();
            if (usage.isObject()) {
                if (!stopped || usageSeen) throw invalid();
                usageSeen = true;
                int input = count(usage, "prompt_tokens");
                int output = count(usage, "completion_tokens");
                int total = count(usage, "total_tokens");
                if (input <= 0 || (output == 0 && (!selector || hasText)) || total != (long) input + output) throw invalid();
                Integer misses = usage.hasNonNull("prompt_cache_miss_tokens")
                        ? count(usage, "prompt_cache_miss_tokens") : null;
                if (misses != null && misses > input) throw invalid();
                CostLedger.CacheHit hit = null;
                if (usage.hasNonNull("prompt_cache_hit_tokens")) {
                    int cached = count(usage, "prompt_cache_hit_tokens");
                    if (cached > input || (misses != null && (long) cached + misses != input)) throw invalid();
                    hit = new CostLedger.CacheHit(cached);
                }
                // Missing hit metadata is unknown, not a measured zero or a hit.
                metadata.usage(new DefaultUsage(input, output, total, hit));
            }
            return new ChatResponse(List.of(new Generation(new AssistantMessage(text))), metadata.build());
        }

        private static int count(JsonNode usage, String key) {
            var value = usage.path(key);
            if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < 0) throw invalid();
            return value.intValue();
        }
    }
}
