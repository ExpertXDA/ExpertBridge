# Prepared avatar bindings and free-touch activation

`Avatars.Parameter.REPLACEMENT_ACTIVATION` (`render.activation`) is an appended integral
recipe parameter. Supported values are:

- `0`: immediate binding visibility, the default when the parameter is omitted.
- `1`: `FREE_TOUCH_TARGET`, visible only with an accepted matching free-touch-v2 target slot.

Policy1 is valid only on a humanoid `Mode.REPLACE` profile. Nonfinite, fractional, out-of-range
values and policy1 on native-appearance/attachment profiles are rejected. Existing general
scene producers omit the parameter and retain immediate behavior. Omission also preserves
old profile bytes exactly; explicitly encoding the newly appended key, even as0, requires a
client that knows it. No new Avatar capability bit, Binding field or wire tag is added.

## Required negotiation

Before transferring or binding a policy1 profile, the caller **must require**
`api.avatarFreeTouches().releaseSupported(viewer)` for that exact viewer. Do not infer this
from another participant or global feature availability. `Avatars.Support.accepts(profile)`
checks only avatar version and required capabilities; it does **not** establish free-touch-v2
support. The policy intentionally adds no unconditional capability bit because old avatar
capability decoders reject unknown bits.

The Paper free-touch producer marks only the recipient, not the native initiator. Its existing
participant checks and `ensure(viewer)` guard require release2 before profile registration or
per-viewer binding, including late observers. The new policy is part of the matched v2 client
contract. An interim older client without this appended recipe ordinal rejects the asset
rather than silently activating it. Legacy-v1 grants and unmarked avatar/profile behavior
remain unchanged; even an otherwise valid manually supplied v1 Grant cannot activate policy1.

## Raw readiness is not foreground ownership

Asset validation, raw binding installation, exact Ready ACK and raw contact-binding lookup
remain unchanged. They must succeed before a Grant can be validated. The foreground selector
alone requires a slot accepted by the existing Grant receiver with protocol version2 and an
exact matching target BindingRef:

- same binding token, actor and raw profile hash;
- current binding revision at least the target reference's minimum revision.

A reserved token, actor-only interest or an old session's slot is insufficient. This is shared
by state-, UUID- and entity-based visual profile lookup. Prepared/no-Grant and rejected-Grant
bindings retain raw storage but select an existing native-appearance binding, or ordinary
vanilla when none exists. This prevents an empty authored-rest pose from replacing the live
player during the required Bind/Ready/Grant handshake.

## Existing lifecycle remains authoritative

An accepted unreleased v2 slot selects the ordinary live-pose replacement even while idle and
without a reaction contribution. Normal release retains the existing reaction and its clock.
For an unsampled frame, the tail is provisionally eligible so the shared runtime can sample it
once. A currently inactive contribution selects native appearance, without deleting dormant
spring history; an active rebound can select the same tail on a later frame. True terminal or
hard retirement removes the target exactly as before. No second sampler, animation timeline,
input authority, camera authority or owner-string heuristic is introduced.

Rejected grants, input reset, world/epoch teardown and stopped slots cannot activate policy1.
A newly installed target binding waits for its own accepted exact Grant instead of borrowing
the old actor's slot. Mutable appearance overlays preserve this nonappearance policy unchanged.

## Binding-scoped sampling after immediate-profile takeover

Foreground activation and reaction sampling are separate gates. Even an unmarked immediate
replacement must not consume an older free-touch slot just because it has the same actor UUID.
All three production sample/interest calls in `ClientAvatarRuntime` pass the selected Binding.
Matching uses token, actor, raw hash and minimum revision before touching frame generation,
reaction clocks, cached contributions or terminal retirement. The initiator can retain ordinary
pose only while its exact referenced binding is active; only the exact target is sampled.
Legacy1 matching behavior is unchanged, while policy1 activation still requires version2.

A newly installed immediate target or initiator therefore cannot borrow old ordinary pose,
facing or reaction, even in the same frame before the next input tick. No tick, transport send
or global cleanup is added to binding installation. Actor-only helpers remain solely for pure
source-math/backward-compatible test entrypoints, with a source contract preventing production
callers. Existing one-sample-per-frame and inactive/rebound tail behavior remain unchanged.

## Verification

- `AvatarActivationTest`: pre-change byte golden, codec round trip, strict values/modes,
  explicit capability-versus-negotiation limitation and appearance-merge preservation.
- `FreeTouchBindingIsolationTest`: exact target/initiator refs, wrong-binding no-mutation,
  valid renewed revision, legacy1 and released inactive/rebound preservation.
- `FreeTouchActivationTest`: exact token/actor/hash/minimum revision, v1 denial, idle activation,
  stop/reset and unrelated new binding checks.
- `tools/tests/avatar-activation/verify.sh`: real server/client registries and receivers with
  native-free platform doubles, including Ready-before-Grant, rejected fence, per-frame
  inactive/rebound/terminal behavior, world/reset and no-native fallback.
- `PaperFreeTouchAppearanceTests`: recipient-only marker and unaffected ordinary scene recipes.

The registry probe executes no Minecraft/native/graphics/audio/socket runtime. Its producer
negotiation check is explicitly structural source-order verification, not a Bukkit server run.
The render route is checked at selection/pose-input boundaries; this is not a pixel-parity claim.
