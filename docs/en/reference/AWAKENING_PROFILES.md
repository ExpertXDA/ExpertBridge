# Awakening clip preparation

ExpertMagic declares the selected Awakening profile through `ResourceProfiles`. Selection for each viewer considers the viewer's form, visible owner, distance, and reduced motion. An open scene uses the existing audience and visibility rules.

The base catalog includes passive effects, native and foreign casts, and Essentia clips. Lux adds the nine foreign-aspect combinations, `NONE` and `LINKS`, entries, loops, exits, and known cues. Ward is an extra pose in the relevant clips. Awakenings that depend on the speed, counters, or state of a future action use the runtime path to prepare its actual key.

Clip compilation runs on an Awakening worker. The owning thread registers immutable definitions. Profile readiness requires the client's acknowledgment of each exact clip. Changing profiles releases the old server pins. Active instances keep their individual leases.

The measured default Lux profile includes 38 clips and 219 mesh IDs. The recorded geometry size is 4,226,561 bytes on the wire and an estimated 25,480,896 bytes resident. The ID pool was sized with an additional 368 mesh IDs from Arcane and LovsPlayer. Geometry and textures have separate byte limits.
