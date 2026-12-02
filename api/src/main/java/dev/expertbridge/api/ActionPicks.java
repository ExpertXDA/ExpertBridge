package dev.expertbridge.api;
import java.util.UUID;
/** Opt-in snapshots only for an existing registered action's PRESS event. */
public interface ActionPicks {int VERSION=1;void require(ActionId action);void release(ActionId action);boolean supported(UUID viewer);}
