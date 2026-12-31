package com.psar.ai.config;

import com.google.genai.errors.ApiException;
import com.psar.ai.service.chat.ChatProvider;
import com.psar.ai.service.chat.OutputBudget;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/** One quota window and one half-open probe per provider instance. Never replay a streamed turn. */
final class ProviderGuard {
    private final Clock clock;
    private final int rpm;
    private Instant minute;
    private Instant blocked;
    private int attempts, failures;
    private boolean probing;
    private long rejected, throttled;
    private static final Pattern RETRY = Pattern.compile("(?i)retry (?:in|after) ([0-9.]+)s");

    ProviderGuard(Clock clock,int rpm) {
        this.clock=clock;
        this.rpm=rpm;
        minute=clock.instant();
    }

    record Snapshot(int attempts,long rejected,long throttled,Instant blockedUntil) {}
    synchronized Snapshot snapshot() { return new Snapshot(attempts,rejected,throttled,blocked); }

    ChatProvider wrap(ChatProvider target) {
        return (messages,delta)->{
            boolean probe=enter();
            try {
                target.stream(messages,delta);
                success(probe);
            } catch (RuntimeException ex) {
                failure(ex,probe);
                throw ex;
            }
        };
    }

    private synchronized boolean enter() {
        Instant now=clock.instant();
        if (!now.isBefore(minute.plusSeconds(60))) {
            attempts=0;
            minute=now;
        }
        if (probing || (blocked!=null && now.isBefore(blocked)) || attempts>=rpm) {
            rejected++;
            throw new IllegalStateException("Provider temporarily unavailable");
        }
        attempts++;
        probing=blocked!=null;
        return probing;
    }

    private synchronized void success(boolean probe) {
        if (probe) { probing=false; blocked=null; }
        if (blocked==null) failures=0;
    }

    private synchronized void failure(RuntimeException failure,boolean probe) {
        if (probe) probing=false;
        // Output limits use an attempt, but do not establish a provider outage.
        if (failure instanceof OutputBudget.Incomplete) return;
        int code=0;
        String retry=null;
        for (Throwable e=failure;e!=null;e=e.getCause()) {
            if (e instanceof ApiException api) {
                code=api.code();
                var match=RETRY.matcher(String.valueOf(api.message()));
                if (match.find()) retry=match.group(1);
            } else if (e instanceof WebClientResponseException web) {
                code=web.getStatusCode().value();
                retry=web.getHeaders().getFirst("Retry-After");
            } else if (e instanceof RestClientResponseException rest) {
                code=rest.getStatusCode().value();
                if (rest.getResponseHeaders()!=null) retry=rest.getResponseHeaders().getFirst("Retry-After");
            }
        }
        if (code==429) throttled++;
        if (++failures<3 && !probe && code!=429 && code!=401 && code!=403 && retry==null) return;
        Instant now=clock.instant();
        Instant until=now.plusSeconds(code==429?60:code==401 || code==403?300:15);
        if (retry!=null) {
            try {
                Instant requested=retry.matches("[0-9]+(?:\\.[0-9]+)?")
                        ?now.plusSeconds((long)Math.ceil(Double.parseDouble(retry)))
                        :ZonedDateTime.parse(retry,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant();
                if (requested.isAfter(until)) until=requested;
            } catch (DateTimeException | ArithmeticException | NumberFormatException ignored) {
                // Retain the default cooldown for malformed headers.
            }
        }
        if (blocked==null || blocked.isBefore(until)) blocked=until;
        System.getLogger(ProviderGuard.class.getName()).log(System.Logger.Level.WARNING,
                "Provider suspended, HTTP {0}, state {1}",code,snapshot());
    }
}
