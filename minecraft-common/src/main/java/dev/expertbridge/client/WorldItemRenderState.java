package dev.expertbridge.client;

/** Identifies an item display render state owned by Bridge's world pool. */
public interface WorldItemRenderState {
    void bridge$markManagedItem();
    boolean bridge$managedItem();
}
