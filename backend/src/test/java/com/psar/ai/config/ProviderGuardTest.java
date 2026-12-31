package com.psar.ai.config;

import com.google.genai.errors.ApiException;
import com.psar.ai.service.chat.OutputBudget;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProviderGuardTest {
    private final Clock clock=mock(Clock.class);

    @Test void incompleteRepliesConsumeAttemptsWithoutOpeningTheOutageCircuit() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        var gate = new ProviderGuard(clock, 3);
        var provider = gate.wrap((messages,emit) -> { throw new OutputBudget.Incomplete(); });
        for (int n = 0; n < 3; n++)
            assertThatThrownBy(() -> provider.stream(List.of(), s -> {}))
                    .isInstanceOf(OutputBudget.Incomplete.class);
        assertThat(gate.snapshot().blockedUntil()).isNull();
        assertThat(gate.snapshot().throttled()).isZero();
        assertThat(gate.snapshot().attempts()).isEqualTo(3);
        assertThatThrownBy(() -> provider.stream(List.of(), s -> {}))
                .hasMessage("Provider temporarily unavailable");
        assertThat(gate.snapshot().rejected()).isOne();
    }

    @Test void honorRetryDelayAndRecoverWithOneProbe() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        var gate=new ProviderGuard(clock,20);
        var calls=new AtomicInteger();
        var provider=gate.wrap((messages,emit)->{
            if (calls.incrementAndGet()==1) throw new ApiException(429,"RESOURCE_EXHAUSTED","Retry in 92.5s");
            emit.accept("OK");
        });
        assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(ApiException.class);
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(91));
        assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(IllegalStateException.class);
        assertThat(calls.get()).isOne();
        when(clock.instant()).thenReturn(Instant.ofEpochSecond(94));
        provider.stream(List.of(),s->assertThat(s).isEqualTo("OK"));
        assertThat(gate.snapshot().blockedUntil()).isNull();
        assertThat(gate.snapshot().throttled()).isOne();
        assertThat(gate.snapshot().rejected()).isOne();
    }

    @Test void capAttemptsAndBreakRepeatedOutages() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        var gate=new ProviderGuard(clock,4);
        var provider=gate.wrap((m,d)->{throw new ApiException(503,"UNAVAILABLE","down");});
        for(int n=0;n<3;n++)
            assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(ApiException.class);
        assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(IllegalStateException.class);
        var limited=new ProviderGuard(clock,1).wrap((m,d)->{});
        limited.stream(List.of(),s->{});
        assertThatThrownBy(()->limited.stream(List.of(),s->{})).isInstanceOf(IllegalStateException.class);
    }

    @Test void authFailuresBlockAndTimeoutOpensCircuit() {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        for (int code:List.of(401,403)) {
            var gate=new ProviderGuard(clock,20);
            var provider=gate.wrap((m,d)->{throw new ApiException(code,"DENIED","fixture");});
            assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(ApiException.class);
            assertThat(gate.snapshot().blockedUntil()).isEqualTo(Instant.EPOCH.plusSeconds(300));
            assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(IllegalStateException.class);
            assertThat(gate.snapshot().attempts()).isOne();
        }
        var gate=new ProviderGuard(clock,20);
        var timeout=gate.wrap((m,d)->{throw new RuntimeException(new java.net.SocketTimeoutException());});
        for (int i=0;i<3;i++)
            assertThatThrownBy(()->timeout.stream(List.of(),s->{})).hasCauseInstanceOf(java.net.SocketTimeoutException.class);
        assertThat(gate.snapshot().blockedUntil()).isEqualTo(Instant.EPOCH.plusSeconds(15));
    }

    @Test void retryHeaderAndOnlyOneSimultaneousProbe() throws Exception {
        when(clock.instant()).thenReturn(Instant.EPOCH);
        var gate=new ProviderGuard(clock,20);
        var headers=new org.springframework.http.HttpHeaders();
        headers.set("Retry-After","125");
        var entered=new java.util.concurrent.CountDownLatch(1);
        var release=new java.util.concurrent.CountDownLatch(1);
        var calls=new AtomicInteger();
        var provider=gate.wrap((m,d)->{
            if (calls.incrementAndGet()==1)
                throw org.springframework.web.client.HttpServerErrorException.create(
                        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"down",headers,null,null);
            entered.countDown();
            try {
                if (!release.await(5,java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError();
            } catch (InterruptedException ex) { throw new AssertionError(ex); }
            d.accept("OK");
        });
        assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(
                org.springframework.web.client.HttpServerErrorException.class);
        assertThat(gate.snapshot().blockedUntil()).isEqualTo(Instant.EPOCH.plusSeconds(125));
        when(clock.instant()).thenReturn(Instant.EPOCH.plusSeconds(125));
        try (var tasks=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
            var probe=tasks.submit(()->provider.stream(List.of(),s->assertThat(s).isEqualTo("OK")));
            try {
                assertThat(entered.await(3,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
                for (int n=0;n<8;n++)
                    assertThatThrownBy(()->provider.stream(List.of(),s->{})).isInstanceOf(IllegalStateException.class);
            } finally { release.countDown(); }
            probe.get();
        }
        assertThat(calls.get()).isEqualTo(2);
        assertThat(gate.snapshot().blockedUntil()).isNull();
    }
}
