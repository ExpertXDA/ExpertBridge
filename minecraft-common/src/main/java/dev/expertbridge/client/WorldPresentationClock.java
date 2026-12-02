package dev.expertbridge.client;

/** Local estimate of the backend's SERVER_TICKS scale, bounded by the last confirmation. */
final class WorldPresentationClock {
    private static final long MAX_PREDICTION_MILLIS = 100;
    private static final double NOMINAL_BUFFER_MILLIS = 100;
    private long confirmed, receivedAt;
    private double renderOrigin, rate = 1, renderRate = 1, jitter;
    private boolean initialized;

    void reset() {
        initialized = false;
        confirmed = receivedAt = 0;
        renderOrigin = jitter = 0;
        rate = renderRate = 1;
    }

    void confirm(long source, long now) {
        if (!initialized) {
            confirmed = source;
            receivedAt = now;
            renderOrigin = source;
            initialized = true;
            return;
        }
        if (source <= confirmed) return;
        double previousRender = presentation(now);
        long interval = Math.max(1, now - receivedAt);
        long step = source - confirmed;
        if (interval <= 500 && step <= 250) {
            double observed = Math.clamp((double) step / interval, .05, 2);
            double deviation = Math.abs(interval - step / rate);
            jitter += (Math.min(150, deviation) - jitter) * .125;
            rate += (observed - rate) * .25;
        }
        confirmed = source;
        receivedAt = now;
        double buffer = Math.clamp(NOMINAL_BUFFER_MILLIS + 2 * jitter, 50, 150);
        renderOrigin = Math.max(previousRender, confirmed - 150);
        double correction = Math.clamp((confirmed - buffer - renderOrigin) / 250, -rate * .5, rate * .5);
        renderRate = rate + correction;
    }

    long confirmed() { return confirmed; }

    double simulation(long now) {
        return !initialized ? 0 : confirmed + Math.min(MAX_PREDICTION_MILLIS, age(now) * rate);
    }

    double presentation(long now) {
        return !initialized ? 0 : Math.min(simulation(now), renderOrigin + age(now) * renderRate);
    }

    private long age(long now) { return Math.max(0, now - receivedAt); }
}
