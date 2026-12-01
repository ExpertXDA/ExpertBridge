# Action 4 free-touch rendering

Source: recovered LovsPlayer 1.5.0 named source (author-authorized inspection/port). Source hashes and extraction transforms are in PROVENANCE.json and extract.py. The original algorithms remain attributable to their authors; this is not a newly invented rig.

Implemented in Bridge common:
- Original TouchSpring and TouchPose numerical algorithms.
- PlayerTouchReaction receive, source-time integration, body reaction, configured head and breast reaction, bounded target-scoped history.
- Native ordinary locomotion is captured as an input to the canonical Bridge rig. Native part pose, scale, visibility, skipDraw and bend are restored in finally. Both participants keep locomotion, including idle grants.
- Authoritative held/fresh-12-tick head/body facing modifies only the evaluated frame, never observer entities. Head yaw is wrapped then clamped to ±65 degrees as TouchFacing.relative.
- One sample per canonical render generation; lease renewal does not restart springs or refresh held-input freshness. Grant revoke clears history. Regressions cover observer grants, recipient isolation, stale sequence, generation rollback and cleanup.
- Reaction is applied before geometry freeze, then the same frame feeds skin, armor, hair, camera and picking.

Deliberately not activated:
- TorsoTouchMesh/TorsoContact are preserved and differentially tested, but original SharedBodyModel.sceneTouch has no assignment in the recovered active source. Enabling it would invent a visual effect.
- PlayerAnimation initiator arm reach requires zone 11 + mode 1. The original action-4 picker excludes zone 11; no reach is invented for supported zones.
- Dormant facial-mesh/eye/mouth passes are not newly enabled. Head acting remains active and is implemented.

Verification (actual mapped Minecraft 1.21.11 compile references, no dummy game classes):
- Whole API/core/minecraft-common compiles; compile.log records output.
- FreeTouchDifferential: 2,735,338 exact assertions. Separately extracted original source methods compare spring/body/head values and breast deltas, plus torso mesh positions/UV/normals/color/light/overlay.
- FreeTouchRegistryTest: 27,000 lifecycle/facing assertions.
- This is numerical/native-compilation evidence, not a GPU screenshot parity claim. Native whole-transport testing currently has the independently reported Java NIO loopback permission blocker; no workaround attempted.

Commands are in verify.sh. Reference sources are regenerated directly from untouched recovered originals by reference.py.
