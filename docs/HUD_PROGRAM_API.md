# UI32 read-only HUD drawing programs

`UiHudProgram` is an optional root `UiDocument.Control` for `Surface.HUD`, negotiated by UI schema 32. It is generic data: no consumer-specific scene or stamina logic lives in the renderer. It cannot open a Screen, capture input, submit actions, read arbitrary client data, evaluate poses, or execute scripts.

## Fixed budgets and validation

A program contains at most 2,048 scalar DAG entries, 768 draw commands, 64 text entries (4,096 characters each), 16 local key-label bindings, 16 resource slices, and 16 interpolation tracks. Scalar references must point strictly backwards. Draw references, enum values, input names, resource dimensions/paths, track ranges and clip balancing are validated on construction and decode. Four nested clips are the maximum. Existing 512 KiB snapshot and HUD group/node/admission limits still apply.

Only a HUD root with no children may use this control. Its local action-label bindings and optional contact owner must belong to the template owner namespace. UI31 or earlier rejects it rather than substituting an incomplete HUD.

## Scalars and local values

The operation set is fixed: constants; typed inputs; native text width; interpolation-track samples; arithmetic; min/max; floor/ceil/truncation; float casts; float or double sine; float rounding; comparisons; selection; and RGB plus bounded alpha packing. Explicit float arithmetic operators preserve a producer's single-precision rounding. There is no parser, loop, recursion, indirect lookup or expression expansion. All non-finite/out-of-range results fail the frame closed.

Typed inputs are GUI viewport dimensions, GUI scale, world game tick, partial tick, local maximum health, absorption, armor, and read-only contact-present/held/zone/mode. Text widths use the native font after resolving local registered action remappings. No per-frame network request is made.

Contact data requires the exact currently authorized owner and scene, a live lease, and valid actor/target bindings. Hover uses the same bounded pick cache as native contact PRESS/MODE. Its key includes render generation, grant revision, camera origin/direction, and target pose inputs. Reset/revocation clears it. Reading HUD contact state does not sample an animation or advance physics.

## Drawing and lifetime

Commands are solid rectangles, resource slices, centered shadow text with shrink-to-fit, and paired scissors. A program chooses a validated scalar for its uniform scale. The renderer restores transform/clip state on exit. Required texture bundles must already be available.

`STANDARD` visibility retains the existing Bridge exclusions. `IN_WORLD` draws with player and level present, GUI visible, and no Screen; debug display, player list, spectator status and death do not introduce extra exclusions.

Tracks use receipt-time world ticks and a producer-specified bounded linear duration. First admission snaps to its target. A changed target starts from the currently sampled value; unchanged targets do not restart interpolation. Changing the program identity resets track state. HUD removal, disconnect/reset or replacement clears its renderer state.

## Authoring and delivery

Use `UiHudProgram.Builder` only as a server-side authoring helper. Its output is immutable validated data. Use `Owner.hud` for admission and `Owner.removeHud` for cleanup. Consumers should retain only successfully admitted snapshots, retry a rejected update, and avoid rebuilding unchanged semantic views. Local animation and native key-label changes do not require new snapshots.
