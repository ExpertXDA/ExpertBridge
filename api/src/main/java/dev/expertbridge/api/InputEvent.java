package dev.expertbridge.api;

import java.util.UUID;

public record InputEvent(
        UUID player,
        ActionId action,
        EventType type,
        long epoch,
        long sequence,
        boolean synthetic, ActionPick pick) {
    public InputEvent(UUID player,ActionId action,EventType type,long epoch,long sequence,boolean synthetic){this(player,action,type,epoch,sequence,synthetic,null);}
}
