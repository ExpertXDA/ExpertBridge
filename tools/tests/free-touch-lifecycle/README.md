# Free-touch release and recipient-view lifecycle

Run `verify.sh <fresh API/core/common classes> <offline dependency classpath> [output]`.
The fixture recompiles the **production** ClientAvatarFreeTouchInput and ClientCameras
against tiny data-only game adapters. It starts no Minecraft, graphics, audio or sockets.
NativeBones is a counted HEAD adapter here: the test proves routing and per-frame reuse,
not rendered camera correctness. The mapped foreground transform tests cover the real
HEAD transform branch; actual multiplayer/loader visual acceptance remains separate.

Permanent JUnit coverage lives in core/FreeTouchViewLifecycleTest and
fabric/FreeTouchReleaseTest and FreeTouchTailSelectionTest. Permanent consumer coverage
lives in touch/FreeTouchDirectorTests and paper/PaperFreeTouchCleanupTests.
