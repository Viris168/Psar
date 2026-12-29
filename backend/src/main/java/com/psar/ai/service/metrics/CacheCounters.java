package com.psar.ai.service.metrics;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.LongAdder;

/** Process lifetime counts. A rejected, stale or corrupt entry counts as a miss. */
@Component
public final class CacheCounters {
    private final LongAdder referenceHits = new LongAdder();
    private final LongAdder referenceMisses = new LongAdder();
    private final LongAdder vectorHits = new LongAdder();
    private final LongAdder vectorMisses = new LongAdder();

    public void reference(boolean hit) { (hit ? referenceHits : referenceMisses).increment(); }
    public void vector(boolean hit) { (hit ? vectorHits : vectorMisses).increment(); }

    public record Snapshot(long referenceHits, long referenceMisses, long vectorHits, long vectorMisses) {}
    public Snapshot snapshot() {
        return new Snapshot(referenceHits.sum(), referenceMisses.sum(), vectorHits.sum(), vectorMisses.sum());
    }
}
