# Imported foreground stance regression

Run the normal repository task (JDK 21, cached/build dependencies as usual):

`gradlew :fabric:test --tests dev.expertbridge.client.AvatarStanceMappedTest`

Both Java test classes and these resources are included by Gradle's existing default test source sets. No registration or build-script changes are needed. No LovsPlayer plugin or external workspace is required for the test.

The 7,959-byte `stance-waiting-help-01.bin` is a frozen AnimationWire clip, not a visual screenshot. Its JSON sidecar pins the exact original-derived input and converter source. It was generated from the shipped help/01 NPC track using `LovsClipConverter.convert(json, "help/01", AvatarRigSchema.rig())`, `LovsRescueCompiler.waiting(new ActionId("test:waiting"), pair.npc().clip())`, then `AnimationWire.encodeClip`. Regenerate only deliberately when reviewing source animation changes; do not replace it with a rest pose to make the regression pass.

The fixture executes actual compiled registry wire handling, extraction/stance, runtime body evaluation and skin snapshot conversion. Native world/skin endpoints and the animation Live clock are inert test endpoints; this does not launch Minecraft or certify network/native rendering. Other existing foreground policy tests verify mapped renderer HEAD and transform exclusions.
