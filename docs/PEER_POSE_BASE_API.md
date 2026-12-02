# Peer pose programs: authored base

`AvatarConstraints` applies a bounded `PeerPoseProgram` to each actor. The default base is the native player pose, retaining the behavior of existing clients and scenes. Plugins can opt into the animation source's authored bone pose by emitting the discrete `peer.authoredBase` scalar with value `1`; the default or `0` selects the native base. Values other than `0` or `1` are invalid. Authored mode preserves the animation's head orientation instead of replacing it with the player's view yaw. The program's own outputs and arm goals are then applied to that authored pose.

Before producing a source with `peer.authoredBase=1`, check `avatarConstraints.authoredPeerBaseSupported(viewer)` for every viewer who may receive that source. The capability is tied to the current connection epoch and is reset on reconnect. Unsupported clients require a source without the scalar (or with value `0`), or an explicit refusal. The client rejects the authored selection if its offer was not negotiated or the active constraint is not programmable. Existing scenes with no selector are unchanged.

This feature changes only presentation composition. Ownership, consent, actor binding, source delivery, lease and Ready checks remain required. The mode does not apply to legacy built-in peer kinds. It is not evidence of visual parity with any particular animation.
