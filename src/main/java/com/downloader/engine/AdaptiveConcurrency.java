package com.downloader.engine;

/** Gradually tests additional HTTP workers against measured throughput. */
public final class AdaptiveConcurrency {
    private final int ceiling;
    private int target;
    private int previousTarget;
    private long lastTime;
    private long lastBytes;
    private double previousRate;
    private boolean settled;
    private int measuredTarget;

    public AdaptiveConcurrency(int ceiling, long bytes, long now) {
        this(ceiling, 4, bytes, now);
    }
    public AdaptiveConcurrency(int ceiling, int initial, long bytes, long now) {
        this.ceiling = Math.max(1, ceiling);
        target = Math.min(Math.max(1, initial), this.ceiling);
        previousTarget = target;
        lastBytes = bytes; lastTime = now;
    }
    public int target() { return target; }
    public int measuredTarget() { return measuredTarget; }
    public int sample(long bytes, long now) {
        if (settled || now - lastTime < 2_000_000_000L) return target;
        double rate = Math.max(0, bytes - lastBytes) * 1_000_000_000.0 / (now - lastTime);
        lastBytes = bytes; lastTime = now;
        if (rate <= 0) return target;
        measuredTarget = target;
        if (previousRate > 0 && rate < previousRate * 1.08) {
            target = previousTarget; measuredTarget = target; settled = true; return target;
        }
        previousRate = rate; previousTarget = target;
        if (target >= ceiling) settled = true;
        else target = Math.min(ceiling, target * 2);
        return target;
    }
}
