# Item data, transfer plans and storage

Production platform adapters currently report item storage unavailable through `ExpertBridgeApi.hasItemStores()`. The `ItemStores` types describe the service contract. Query availability on the owning server thread before using it.

## Native item data

`PaperItems` uses Paper 1.21.11 `ItemStack.serializeAsBytes` and `deserializeBytes`, `isSimilar` and the effective stack limit. Item format is `paper:itemstack_1.21.11`. The codec copies arrays and runs on the server thread. Authoritative item bytes come from the server. UI display JSON has a 4096-character and depth-24 limit. A display failure preserves the authoritative item.

`core.ItemTransfers` produces an immutable transfer plan with expected before/after states for the affected slots and carried stack. It handles left and right clicks, splitting rounded up, single insertion, merging, swapping, stack limits, filters and read-only slots. A shift or API transfer merges matching stacks first, fills eligible empty slots and keeps the exact remainder at the source. Applying a plan requires reservation, permissions and revalidation of the container, revision and before states. Validate again after cancellable callbacks, and guard against recursive changes to the same participants.

## Journal and recovery

`core.ItemJournal` stores complete item bytes and intents. Its open, read, prepare, commit, abort, recovery and resolve methods return futures. One worker performs file I/O. Use the platform executor for callbacks that touch platform state.

Format 2 uses `items.ebj`, SHA-256, a 64 MiB total limit, a 1 MiB item/evidence limit and an exclusive writer lock. It forces a temporary snapshot before atomic replacement. Unknown or invalid files are preserved for investigation. An I/O failure closes further operations until reopen.

`BRIDGE_ONLY` commits all changes and the outcome ID in one snapshot. Duplicate IDs do not apply the effect again. An unfinished internal operation is aborted on reopen because its slots remain in the before state. A pending VANILLA, WORLD or EXTERNAL operation remains reserved until resolved. `resolve(operation, apply, proof)` writes a durable audit record before releasing the reservation. The platform coordinator must authenticate the operator and verify external evidence. Before-state bytes alone cannot establish that the object disappeared from its other participant.

There are at most 64 queued operations and 16 MiB of estimated retained work. Backpressure returns a failed future before changing journal state. Retry after drain with the same operation UUID. Close stops admission and drains accepted operations. Wait for close off the server tick. A cancelled future does not determine the state of an already accepted mutation.

`core.PlayerSlotData` encodes player UUID, server ID, revision, groups, item bytes, recovery bytes, SETTLED/OPEN/QUARANTINED phase and before evidence. Format 1 is capped at 8 MiB and validates checksums and identity. Integration into persistent player data requires a platform owner.

## Verification scope

`ItemTransfersTest` covers matches, limits, filters and exact remainders. Journal tests cover replay, truncation, writer locking, ambiguous external intents and four process-crash boundaries. `PlayerSlotDataTest` covers the opaque bytes and identity checks. Inventory lifecycle tests cover sessions, backpressure and server-side repetitions.

The laboratory cursor example uses real Paper carried stacks and one in-memory demo slot. Use it for isolated verification. Production durability for native player data, the world or external participants requires a coordinator across those stores and its own crash/recovery tests.
