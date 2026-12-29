package com.psar.ai.service.chat;

import com.psar.ai.config.AiProperties;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ChatLimitsTest {
    private final AtomicLong time = new AtomicLong();

    @Test
    void enforcesBothConcurrencyCapsAndReleasesExactlyOnce() {
        var settings = mock(AiProperties.class);
        when(settings.maxConcurrentStreams()).thenReturn(2);
        when(settings.maxStreamsPerUser()).thenReturn(1);
        when(settings.requestsPerMinute()).thenReturn(20);
        var limits = new ChatLimits(settings, time::get);
        var first = limits.acquire(1);
        assertThatThrownBy(() -> limits.acquire(1)).isInstanceOf(ChatLimits.Limited.class);
        var second = limits.acquire(2);
        assertThatThrownBy(() -> limits.acquire(3)).isInstanceOf(ChatLimits.Limited.class);
        first.close();
        first.close();
        var third = limits.acquire(3);
        assertThatThrownBy(() -> limits.acquire(1)).isInstanceOf(ChatLimits.Limited.class);
        second.close();
        third.close();
    }

    @Test
    void rollingWindowOnlyExpiresOldRequests() {
        var settings = mock(AiProperties.class);
        when(settings.maxConcurrentStreams()).thenReturn(2);
        when(settings.maxStreamsPerUser()).thenReturn(1);
        when(settings.requestsPerMinute()).thenReturn(2);
        var limits = new ChatLimits(settings, time::get);
        limits.acquire(1).close();
        time.set(Duration.ofSeconds(59).toNanos());
        limits.acquire(1).close();
        assertThatThrownBy(() -> limits.acquire(1)).isInstanceOf(ChatLimits.Limited.class);
        limits.acquire(2).close();
        time.set(Duration.ofMinutes(1).toNanos());
        limits.acquire(1).close();
        assertThatThrownBy(() -> limits.acquire(1)).isInstanceOf(ChatLimits.Limited.class);
    }

    @Test
    void oneDeadlineAcrossPhases() {
        var budget = new TurnBudget(Duration.ofSeconds(45), time::get);
        time.set(Duration.ofSeconds(35).toNanos());
        assertThat(budget.remaining()).isEqualTo(Duration.ofSeconds(10).toNanos());
        time.addAndGet(Duration.ofSeconds(10).toNanos());
        assertThatThrownBy(budget::remaining).isInstanceOf(TurnBudget.Timeout.class);
    }
}
