package dev.expertbridge.core;

/** Pure radial geometry and one-shot lifecycle. */
public final class UiRadialHold {
    public static final int WAIT = -2, CANCEL = -1;
    private boolean finished;
    private final long opened;
    public UiRadialHold(long opened) { this.opened = opened; }
    public boolean finished() { return finished; }
    public void cancel() { finished = true; }
    public int poll(boolean down, int sector, int count, boolean enabled, boolean valid,
                    long now, int timeoutMillis) {
        if (finished) return WAIT;
        if (!valid || now - opened >= timeoutMillis || now < opened) {
            finished = true;
            return CANCEL;
        }
        if (down) return WAIT;
        finished = true;
        return enabled && sector >= 0 && sector < count ? sector : CANCEL;
    }
    public static int sector(double x, double y, double cx, double cy, double diameter,
                             int count, double inner, double outer) {
        double dx = x - cx, dy = y - cy, distance = Math.hypot(dx, dy);
        if (count < 2 || count > 12 || !Double.isFinite(diameter) || diameter <= 0
                || !Double.isFinite(inner) || !Double.isFinite(outer) || inner < 0
                || inner >= outer || outer > .5 || !Double.isFinite(distance)
                || distance < diameter * inner || distance > diameter * outer) return CANCEL;
        double step = Math.PI * 2 / count;
        return Math.floorMod((int) Math.floor((Math.atan2(dy, dx) + Math.PI / 2 + step / 2) / step), count);
    }
}
