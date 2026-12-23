# Item data, transfer plans and storage

Paper and Leaf 1.21.11 expose item storage through `ExpertBridgeApi.hasItemStores()` and `itemStores()`. This is a backend service, including behind Velocity. Call it on the owning server thread.

Register a namespace, define groups with the `KEEP` death policy and grant access to the current player connection using `Owner.availability`. Deposit and withdraw move up to the requested amount between a personal cell and a native storage slot numbered 0–35. Transfer moves items between two cells of the same owner. Transaction events identify a native slot through `ItemStores.PLAYER_INVENTORY` and its numeric key. The service reserves the player during the operation, supports cancellation through `before`, revalidates the inventory after callbacks and emits `after` following application.

`readPersonal(player, cells)` reads up to 256 granted cells from one playerdata snapshot. For a server recipe, pass the exact expected values and the server-generated replacements to `updatePersonal(player, changes)`. A stale cell rejects the entire recipe. The transaction can fill `OUTPUT_ONLY` or read-only personal cells. Native inventory and cursor transfers use `deposit`, `withdraw` and `click`. A long-running recipe can reserve ingredients in one update and persist the pending batch in another cell included in that same update.

Personal cell data and native inventory are stored in the same playerdata snapshot. `APPLIED` confirms the in-memory server operation. The ordinary Minecraft save cycle persists it. Closing an owner preserves its items. Unknown or damaged payloads remain in place and block further movement. The `DROP` and `FOLLOW_VANILLA` policies require further coordination.

Forced-stop tests on Leaf 166 with synchronous playerdata writes cover two checkpoints. Stopping between the PDC and native slot updates restored the original file. Stopping after the native save returned restored the new file. The test compares complete files byte for byte and checks item counts and components on both sides of the transfer.

`Owner.click(player, cell, right)` applies a left or right click between a personal cell and the native cursor in the ordinary player inventory. While the cursor is managed, left and right clicks into normal inventory slots remain available. Closing the inventory returns the stack to a suitable slot. A full inventory, disconnect, death or restart settles the stack into personal recovery. The player can claim it with `/expertbridge recover-items`, or a plugin can call `claimRecovery(player)`. Unexpected changes to the real cursor preserve the saved evidence and block automatic claims. Cursor management requires synchronous inventory events on Leaf.

## Shared cells

Use `Owner.defineShared` with the `KEEP` policy and grant `availability` to each current connection. All granted players see the same cells. The backend stores them in the ExpertBridge data folder at `shared-items/items.ebj`, across owner closure and server restart. Each backend behind Velocity has a separate store.

- `readShared(player, cells)` returns one consistent snapshot of up to 256 cells and 8 MiB of item data. An empty cell appears as `Optional.empty()`.
- `transferShared(player, from, to, amount)` moves items between the owner's shared cells. It enforces the destination filter and stack limit as well as read-only protection on both cells. A competing action against either reserved cell returns `BUSY`. Read the new snapshot before offering another action with the current UI revision.
- `updateShared(player, changes)` lets trusted owner code commit a recipe as one change. Supply exact expected `before` items from the snapshot and server-generated `after` items. The service compares every expected value and checks the filters and limits. A stale snapshot returns `STATE_CHANGED`. The owner can write recipe outputs to read-only cells. Client input should identify the action, recipe and requested quantity.

Declare a recipe result with `ItemStores.SlotAccess.OUTPUT_ONLY`. The owner puts the result in the cell with `updateShared`. Players can collect it with `withdrawShared`, `transferShared`, or `clickShared`. Player operations reject deposits and swaps with incompatible stacks. Right-clicking with an empty cursor takes half the result, rounded up. Right-clicking with a compatible stack takes one item if it fits.

Invoke the methods on the owning server thread and handle their futures asynchronously. During normal operation, completions and `before` and `after` callbacks run on the server thread. During shutdown, a worker can deliver the outcome of an already accepted commit. `before` can cancel, and `after` sees durable changes. A transfer between two shared cells uses a single journal replacement. `APPLIED` also covers an operation that requires no change. Blocking in `join()` on a server tick prevents completion.

### Shared cells and native inventory

`depositShared(player, inventorySlot, cell, amount)` and `withdrawShared(player, cell, inventorySlot, amount)` work with native slots 0–35. Bridge reserves the shared cell, applies the native change on the server thread and saves a checkpoint marker in the inventory's playerdata snapshot. A worker checks the primary file for that marker before the journal commits. Opening the journal after a restart finalizes a confirmed change without reapplying the inventory mutation. Seeing the previous marker in a new process aborts the uncommitted transfer. Ambiguous evidence or a verification timeout leaves the affected cell reserved and returns `RECOVERY_REQUIRED`. Reopening the backend checks the file again.

Disabled playerdata saving and Leaf's parallel world ticking return `UNSUPPORTED`. The native save still performs the work required by the server's save mode. Disk verification and journal writes run off the server thread. The original `deposit`, `withdraw`, and `click` methods operate on personal cells.

`clickShared(player, cell, right)` handles left and right clicks on a shared cell in the ordinary player inventory overlay. It applies the same item and filter rules as personal cells. If the player already picked up a vanilla stack, Bridge first checkpoints that original cursor in playerdata and waits for confirmation before reserving the shared cell. A second checkpoint records the new cursor and the transfer marker. Before applying the change, Bridge rechecks the connection, window and cursor.

Left and right clicks into ordinary inventory slots continue to use the managed cursor. Closing the inventory returns the remaining stack to a compatible native slot if space is available. Forced closure, a full inventory or a restart uses the same `/expertbridge recover-items` path as personal cells. The shared transaction's `cursorBefore` and `cursorAfter` expose the complete server-side item data.

## Native item data

`PaperItems` uses Paper 1.21.11 `ItemStack.serializeAsBytes` and `deserializeBytes`, `isSimilar` and the effective stack limit. Item format is `paper:itemstack_1.21.11`. The codec copies arrays and runs on the server thread. Authoritative item bytes come from the server. UI display JSON has a 4096-character and depth-24 limit. A display failure preserves the authoritative item.

`core.ItemTransfers` produces an immutable transfer plan with expected before/after states for the affected slots and carried stack. It handles left and right clicks, splitting rounded up, single insertion, merging, swapping, stack limits, filters and read-only slots. A shift or API transfer merges matching stacks first, fills eligible empty slots and keeps the exact remainder at the source. Applying a plan requires reservation, permissions and revalidation of the container, revision and before states. Validate again after cancellable callbacks, and guard against recursive changes to the same participants.

## Journal and recovery

`core.ItemJournal` stores complete item bytes and intents. Its open, read, prepare, commit, abort, recovery and resolve methods return futures. One worker performs file I/O. Use the platform executor for callbacks that touch platform state.

Format 2 uses `items.ebj`, SHA-256, a 64 MiB total limit, a 1 MiB item/evidence limit and an exclusive writer lock. It forces a temporary snapshot before atomic replacement. Unknown or invalid files are preserved for investigation. An I/O failure closes further operations until reopen.

`BRIDGE_ONLY` commits all changes and the outcome ID in one snapshot. Duplicate IDs do not apply the effect again. An unfinished internal operation is aborted on reopen because its slots remain in the before state. A pending VANILLA, WORLD or EXTERNAL operation remains reserved until resolved. `resolve(operation, apply, proof)` writes a durable audit record before releasing the reservation. The platform coordinator must authenticate the operator and verify external evidence. Before-state bytes alone cannot establish that the object disappeared from its other participant.

There are at most 64 queued operations and 16 MiB of estimated retained work. Backpressure returns a failed future before changing journal state. Retry after drain with the same operation UUID. Close stops admission and drains accepted operations. Wait for close off the server tick. A cancelled future does not determine the state of an already accepted mutation.

`core.PlayerSlotData` encodes player UUID, server ID, revision, groups, item bytes, recovery bytes, SETTLED/OPEN/QUARANTINED phase and before evidence. Format 1 is capped at 8 MiB and validates checksums and identity. The Paper service stores this format in the player PDC.

## Verification scope

`ItemTransfersTest` covers matches, limits, filters and exact remainders. Journal tests cover replay, truncation, writer locking, ambiguous external intents and four process-crash boundaries. `PlayerSlotDataTest` covers the opaque bytes and identity checks. Inventory lifecycle tests cover sessions, backpressure and server-side repetitions.

The laboratory cursor example uses real Paper carried stacks and one in-memory demo slot. Use it for isolated verification. The personal-slot service uses the native snapshot boundary. Transfers with world or external participants require a coordinator and their own crash and recovery tests.
