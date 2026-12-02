package dev.expertbridge.core;

/** Client admission guard: explicit feature announcement, current consent/epoch, replay and spam limits. */
public final class ClientNoticeReplica {
    private long epoch, sequence;
    private boolean announced;
    private ClientNoticeBudget budget = new ClientNoticeBudget();
    public void reset() { announced = false; epoch = 0; sequence = 0; budget = new ClientNoticeBudget(); }
    public void announce(long epoch) {
        if (!announced || this.epoch != epoch) { reset(); this.epoch = epoch; announced = true; }
    }
    public boolean accept(ClientNoticeWire.Show notice, boolean active, long currentEpoch, long now) {
        if (!active || !announced || epoch != currentEpoch || notice.epoch() != epoch
                || notice.sequence() <= sequence) return false;
        // A rate-limited frame still consumes its sequence: it cannot be replayed later.
        sequence = notice.sequence();
        return budget.take(now, ClientNoticeWire.encode(notice).length);
    }
}
