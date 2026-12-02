# Camera version4

`Cameras.Pose` accepts optional `Cameras.Fov(minimum, weightChannel)`. The client reads the finite0..1 weight from the same cached segmented-avatar frame used by camera/body/armor. It applies `base + (max(minimum, base) - base) * weight` only for the local actor in the actual first-person perspective. User FOV options are never modified. Expiry, disconnect, missing scalar or missing binding restores ordinary output. No new animation clock is created.

`Cameras.Orbit` optionally accepts `OrbitSeed(yaw,pitch)`; otherwise it retains previous behavior of seeding native player view. Seeds apply once per camera token, then source-order mouse float-delta accumulation, yaw wrapping and configured pitch clamping apply. Existing Java constructors are preserved. Version3 clients are rejected before receiving version4 data. The bounded camera packet maximum is768bytes.

The LovsPlayer source uses minimum82, smooth24tick entry and last24tick exit. Sleep exit120, affection exit100; consumers supply these envelopes as camera.fovWeight using their existing animation phase. Downed source initializes yaw to authoritative saved heading and pitch25, with pitch limits±89. Numerical/wire/compile tests passed; native FOV and perspective-switch visual testing remains pending.
