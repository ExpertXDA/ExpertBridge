# Historical avatar integration checkpoint

## Current-status note, 2026-11-12

This document records an earlier integration checkpoint. In particular, its late body-only `submitModel` redirect and “retains native entity transforms” description below is superseded by [current foreground render policy](avatar-foreground-render-policy.md), which owns the current transform/overlay/hair policy. Do not infer the current implementation from that historical bullet. Native additive appearance continues to use its ordinary native lane.

Paper now wires saved appearance, GUI/hair transactions, paired sleep/affection effects, free touch and other gameplay consumers. Focused current render, effective-style and receiver-touch lifecycle checks belong to their individual repair reports. Old assertion counts and mapped compilation below are evidence only for that earlier source snapshot; they are not the final aggregate count.

The full LovsPlayer runtime remains behind `isolated-scene-lab: false` by default, new-services Velocity remains unsupported, and current versions are temporary previews pending coordinator freeze. Latest native visual/audio/remapping/three-loader/multiplayer acceptance is not_run after the previously recorded Java NIO permission denial. No latest pixels or gameplay parity are claimed.

## Original checkpoint record

### Avatar integration checkpoint

The Bridge-owned segmented profile is now admitted for internal native verification with explicit first-person policy and authoritative per-binding placement. Arbitrary static replacements remain rejected. Runtime screenshot parity is not yet certified.

Implemented native path:
- One cached actor frame begins before camera extraction. Body/hair physics advance once per actor tick.
- Original dynamic body geometry, shaped torso, continuous limbs, hair, armor and contact deformation are frozen before submission.
- Body-only submitModel redirect retains native entity transforms, labels and shadows. Materials preserve translucent skin versus cutout hair.
- Native armor is suppressed only when the same frame exists, then submitted through EquipmentLayerRenderer using copied equipment and exact imported geometry.
- NativeBones body/head/limb anchors use the same frozen rig, avoiding an independent pose evaluation. Imported equipment sockets are not yet exposed.
- Authorized contact output is consumed only in later generations; actor pose and target deformation are separate. Final frame publication uses original world transform and canonical binding identity.
- Profile readiness acknowledges exact epoch, viewer, actor, hash and revision. Renewal requires a new ACK. Server contact authorization can use ownedReady.

Validation at this checkpoint: API/core and complete minecraft-common compile against actual mapped Minecraft 1.21.11 dependencies. 4,404 native geometry assertions and 231 API/wire/server assertions pass. These are not screenshot parity or game-launch tests.

Role conversion/joining metadata, hand hook, placement, preview provider and acknowledged profile-specific admission are connected. Remaining: imported equipment attachment sockets beyond required native armor, sleep-specific separate effects/camera policy, and actual client startup/mixin/render comparisons. Do not claim full visual parity from compile or geometry tests alone.

Source provenance is recorded in the portable mesh extraction manifests and armor/contact conversion reports. Post-extraction integration additions in ImportedHumanoidProfile include immutable detached contact response application; rerunning the original extraction generator without updating its header would omit that integration addition.
