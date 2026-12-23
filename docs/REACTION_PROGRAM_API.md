# Owner-authored reaction programs

Bridge contains no built-in pet, cheek, carry, or hand-hold pose selection. The owning plugin supplies bounded data through the public API. Experimental earlier peer and free-touch packet formats are deliberately rejected.

## Free reactions

`AvatarFreeTouches.State.withProgram(AvatarReactionProgram)` selects the current program. An omitted program is empty: a zone identifier does not select any animation. Zone identifiers are opaque values from 0 through 127, with -1 indicating no contact. In particular, 11 and 12 have no special engine meaning.

The four spring-target expressions produce X, Y, Z and an activity envelope. Their parameters are: age ticks, held (0/1), drag X/Y/Z, side, head strength, emotion strength (zero when expressions are disabled). Output-channel expressions additionally receive spring X/Y/Z and envelope at indices 8 through 11. Expressions cannot access implicit TIME, INDEX or RANDOM. Programs have at most 48 channels and 2048 operations in total.

Channels name a bone, an axis, and a BODY or CONFIGURED stage. ADD applies a weighted offset; TOWARD blends toward an authored angle; CAPTURED blends toward the first configured angle plus an authored offset. Configured rotations use degrees at the API boundary and radians internally. Captured angles and springs survive grant renewals and resets of server input age are ignored within the same scene/serial. A new scene or serial resets their history. Per-frame results are detached from mutable spring state; a repeated sample at the same clock time is reused. Rewinding the client clock clears the history.

Age and spring integration use the existing client presentation clock. Active input expires after twelve unrefreshed client ticks. A release revokes authority immediately; an already evaluated target reaction may retain a visual tail for at most ninety ticks. Release/appearance acknowledgements never restore input authority.

`Settings.pick` is an `AvatarPickVolume`: at most 32 acyclic rig nodes and 64 boxes. Nodes have explicit parent, pivot and optional view-angle transform. Boxes carry opaque region identifiers and separate normal/slim X bounds. An empty volume admits no local hit. `scrollZones` and `modes` define the input rule; there are no hardcoded head zones or two-mode toggle in Bridge. The server plugin still owns authoritative hits, consent, reach and gameplay effects.

Free-touch protocol version is 3, SET tag 8; earlier SET tags are rejected. Packets are bounded to 32768 bytes, with bounded nested expressions and volume counts.

## Contact head channels

`AvatarContacts.Point.withHeadProgram(ContactHeadProgram)` supplies three expressions in yaw/pitch/roll order, in degrees. Inputs are contact amount, pressure, horizontal/vertical input, age ticks, head strength and stable phase. The default is zero. No contact installs an implicit emotional expression or head oscillation. The owning plugin can author such behavior explicitly. Contact protocol version is 4; older capability versions are refused.

## Authored coordinate conversion

Recipe parameters `MODEL_ROOT_COORDINATES` and `COMPOSE_CHEST_ROTATION` select explicit coordinate conversion. `transition.entryWeight` controls entry blending. These flags describe transforms and do not identify gameplay participants or scenes.

## Transport

Paper defaults to asynchronous preparation and bounded protected dispatch. Explicit values in an existing config remain authoritative. Bukkit-facing work and API authorization callbacks stay on their owning thread; preparation workers never gain Bukkit authority. The protected clock lane prevents animation time updates from starving behind large resource queues. Queue saturation, lease cleanup, owner reentry and worker shutdown have separate regression checks.

## Ownership and attribution

The reusable segmented model, geometry and physics types live in `dev.expertbridge.avatar`. Copyright/provenance notices remain in source and licenses. Source-specific pose/reference implementations exist only under test sources and are not packaged into runtime JARs. The matching LovsPlayer consumer owns its reaction expressions, hit volumes, mode choices and scene decisions.
