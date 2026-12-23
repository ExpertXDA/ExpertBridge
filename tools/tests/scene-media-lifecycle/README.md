# Offline SceneMedia receiver lifecycle regression

This compiles the **production** `ClientSceneMedia` and uses the real API, wire codecs and `SceneMediaVoiceTracker`. Only Minecraft/native boundaries are replaced by the explicit stubs in this directory. It does not launch Minecraft, OpenAL, network transports, or an original mod JAR.

Run after freshly compiling API/core:

```
bash tools/tests/scene-media-lifecycle/verify.sh <API/core classes> <dependency classpath including Gson> [output directory]
```

Coverage includes both original-valid 33-cue audit fixtures, native pools of 2/8, failed allocation, late cue after native completion with stale native `isActive`, pending stream opening, decoder EOF versus native close, duplicate/illegal-loop callbacks, concurrent open/teardown, source/game pause, offset resume, seek outside/back into a cue, distance eligibility, audio disable/mute, lease renewal, reference replacement, 100 repeated passes, expiry, consent/disconnect reset, and explicit 32-real-voice admission diagnostics with a deliberately enlarged fake native pool.

The sound stub models the inspected 1.21.11 common allocation order: native allocation completes before play returns, successful pending streams are active before decoder open, and stream close marks actual channel disposal. It deliberately simulates stale `isActive` after stream close. Actual loader patches/device behavior and audible playback require separate validation.

The `fixtures` retain the two bounded audio counterexamples from the original-source admission audit. Their source ordering/timing/gain are unchanged. The probe uses synthetic PCM and explicit native completion, rather than decoding/playing the bundled MP3. `make_stubs.py` regenerates the checked-in stubs; generated stubs are already present, so Python is not needed for verification.
