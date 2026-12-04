# Distribution notices

ExpertBridge is distributed under the [ExpertBridge Use and Distribution Terms](../../LICENSE.md).

On Fabric, Bridge embeds the same remapped ExpertResourcePacks 1.2.1 artifact available as a standalone mod. ExpertResourcePacks is developed and distributed under the terms of its own project.

The Paper and Fabric builds include Chicory 1.7.5 under the Apache License 2.0. See the [license text](../licenses/Chicory-LICENSE.txt) and the [upstream release source](https://github.com/dylibso/chicory/tree/181f6175ec08d3a08de1bbad8db09b8f20ef271c).

The Fabric, NeoForge and Forge clients include the TwelveMonkeys ImageIO WebP reader 3.15.3 and its support libraries under the BSD 3-Clause License. See the [license text](../licenses/TwelveMonkeys-LICENSE.txt) and the [upstream release source](https://github.com/haraldk/TwelveMonkeys/tree/twelvemonkeys-3.15.3).

The 4.0 Paper JAR includes Bouncy Castle 1.86 for media certificates and Concentus 1.0.1 for Opus. Their MIT and BSD-style license notices are in `META-INF/licenses/BouncyCastle-LICENSE.md` and `META-INF/licenses/Concentus-LICENSE.txt` inside that JAR.

The 4.0 Fabric, NeoForge and Forge clients include the [webrtc-java 1.0.2 bindings and WebRTC native libraries](https://github.com/devopvoid/webrtc-java) for microphone processing. The Apache 2.0 license, WebRTC BSD license and third-party notices are under `META-INF/licenses/webrtc-java/` inside each JAR.

Minecraft and platform APIs are governed by their respective projects. The build downloads the compile-only Spigot and Velocity API files separately and verifies their hashes. These files are excluded from source and binary distributions.
