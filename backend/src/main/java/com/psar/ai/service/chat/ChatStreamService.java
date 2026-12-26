package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import com.psar.ai.dto.request.SendMessage;
import com.psar.ai.service.tool.Actor;
import com.psar.ai.service.chat.ConversationService.Turn;
import com.psar.common.exception.ApiException;
import com.psar.common.exception.ErrorCode;
import com.psar.common.exception.NotFoundException;
import com.psar.common.handler.ErrorResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Service
@RequiredArgsConstructor
public class ChatStreamService {
    private final ConversationService conversations;
    private final AiProperties settings;
    private final ObjectProvider<ChatProvider> providers;

    private final ConcurrentHashMap<Actor.Turn, Runnable> active = new ConcurrentHashMap<>();

    public void cancel(long userId, UUID conversationId, UUID clientMessageId) {
        var cancel = active.get(new Actor.Turn(userId, conversationId, clientMessageId));
        if (cancel == null) throw NotFoundException.of("Active turn");
        cancel.run();
    }

    public SseEmitter stream(long userId, UUID conversationId, SendMessage request) {
        var provider = settings.enabled() ? providers.getIfAvailable() : null;
        if (provider == null) throw new Unavailable();
        var turn = conversations.reserve(userId, conversationId, request);
        var emitter = new SseEmitter(settings.timeout().toMillis());
        var session = new Session(turn, emitter);
        // Queue start before handing off to the worker so MVC commits the SSE headers on its own thread.
        session.send(new ChatEvent.Start(turn.clientMessageId(), 1));
        var key = new Actor.Turn(userId, conversationId, request.clientMessageId());
        var worker = Thread.ofVirtual().unstarted(() -> {
            try {
                session.run(provider);
            } finally {
                active.remove(key);
            }
        });
        Runnable cancel = () -> {
            if (session.stop(false)) {
                active.remove(key);
                worker.interrupt();
                emitter.complete();
            }
        };
        active.put(key, cancel);
        emitter.onTimeout(cancel);
        emitter.onError(error -> cancel.run());
        emitter.onCompletion(cancel);
        worker.start();
        return emitter;
    }

    private class Session {
        private final Turn turn;
        private final SseEmitter emitter;
        private volatile boolean terminal;
        private int seq = 1;
        private final StringBuilder reply = new StringBuilder();

        Session(Turn turn, SseEmitter emitter) {
            this.turn = turn;
            this.emitter = emitter;
        }

        void run(ChatProvider provider) {
            UUID id = turn.clientMessageId();
            try {
                if (terminal) return;
                String language = "km".equals(turn.language()) ? "Khmer" : "English";
                provider.stream("Reply in " + language + ".\n" + turn.text(), text -> {
                    if (terminal) throw new IllegalStateException("Stream closed");
                    conversations.checkAccess(turn);
                    reply.append(text);
                    send(new ChatEvent.Delta(id, ++seq, text));
                });
                if (reply.toString().isBlank()) throw new Unavailable();
                if (finish()) {
                    send(new ChatEvent.Done(id, ++seq));
                }
            } catch (UncheckedIOException disconnected) {
                stop(false);
            } catch (RuntimeException failure) {
                if (stop(true)) {
                    try {
                        send(new ChatEvent.Error(id, ++seq,
                                ErrorResponse.of(ErrorCode.AI_UNAVAILABLE, "Chat unavailable")));
                    } catch (UncheckedIOException ignored) {
                        // Client disconnected while the provider was failing.
                    }
                }
            } finally {
                emitter.complete();
            }
        }

        // Serialize cancellation and the final commit. Never hold this lock during generation or I/O to the client.
        private synchronized boolean finish() {
            if (terminal) return false;
            boolean saved = conversations.complete(turn, reply.toString());
            terminal = true;
            return saved;
        }

        private synchronized boolean stop(boolean failed) {
            if (terminal) return false;
            terminal = true;
            conversations.stop(turn, failed);
            return true;
        }

        private void send(ChatEvent event) {
            try {
                emitter.send(SseEmitter.event().name(event.eventName()).data(event, MediaType.APPLICATION_JSON));
            } catch (IOException ex) {
                throw new UncheckedIOException(ex);
            }
        }
    }

    private static class Unavailable extends ApiException {
        Unavailable() {
            super(ErrorCode.AI_UNAVAILABLE, "Chat unavailable");
        }
    }
}
