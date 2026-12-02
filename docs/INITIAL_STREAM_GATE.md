# Initial source gate for scalar streams (development)

The segmented-avatar initial gate accepts an owned, delivered scalar stream as well as a clip. The caller must check `Avatars.initialStreamSourceSupported(viewer)`, bind the replacement with `bindDormant`, wait for the raw binding ACK, publish a full non-empty scalar pose to an `AvatarRigSchema` stream, and use `revealInitialStreamSource` with that stream's exact target generation and session reference. The server checks actual per-viewer delivery and ownership; the client keeps the normal foreground until a finite sample from that exact stream has been evaluated for the current frame.

The stream capability is negotiated separately from the original clip gate. Unsupported clients return false and callers must choose an explicitly safe fallback or refuse the interaction. Neither a successful reveal nor a raw binding ACK is an evaluated-frame ACK. This gate is one-shot: it does not guarantee continuity or authority after opening. Stop, consent, resource ownership, camera and physics remain the caller's responsibilities.

This feature does not implement an interaction, an IK policy, pair smoothing, or a gameplay animation. Unit/component tests are not native rendering acceptance; use sequential in-game frames and explicit Stop/reconnect/observer tests before release.
