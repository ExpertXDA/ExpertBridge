# Native-free avatar activation probe

Compiles the actual server/client avatar registries, free-touch receiver/render slot registry,
profile codec, Paper free-touch profile producer and pure pose adapters. It uses in-memory
platform doubles generated from the existing lifecycle fixtures. No Minecraft/native,
graphics/audio or socket runtime is required or executed.

```
bash tools/tests/avatar-activation/verify.sh COMPILED_API_CORE_COMMON "GSON_JAR:JOML_JAR" ISOLATED_OUTPUT LOVSPLAYER_SOURCE
```

Runtime dependencies must remain pure Gson/JOML plus compiled Bridge classes, not game or
native jars. The final producer check is explicitly a source-order contract, not a Bukkit test.

Covered: raw binding Ready before visual activation; state/UUID/entity selector consistency;
reserved-token-only denial; exact v2 idle activation; legacy1 denial; epoch-fence rejection;
released inactive/native/rebound/terminal paths; new-binding/old-slot mismatch; reset/world
cleanup; same-frame unmarked target/initiator takeover before any input tick; existing immediate profiles; vanilla fallback when no native appearance is bound.

`AvatarActivationTest` additionally freezes an actual pre-change immediate profile byte vector,
validates values/modes and documents the separate release2 negotiation precondition.
`FreeTouchActivationTest` verifies exact target token/actor/hash/minimum-revision identity.
