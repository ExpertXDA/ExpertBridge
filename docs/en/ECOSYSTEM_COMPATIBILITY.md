# Compatibility across the ecosystem

[English](ECOSYSTEM_COMPATIBILITY.md) | [Русский](../ru/ECOSYSTEM_COMPATIBILITY.md)

On a test server, install the server Bridge JAR for Paper or Leaf and equip players with the Bridge build for their own loader. Keep dependent plugins as separate downloads. The [platform guide](COMPATIBILITY.md) lists the platform requirements.

Test the installed versions in the combinations you intend to run. Exercise prepared resource loading in ExpertMagic, animations and effects in ExpertEcho and ExpertCombat, camera features in LovsPlayer, and the ExpertChat messenger, calls and music. Also run the dependent features while the audio and video transports are closed.

For LastThread, hold the cocoon key, open chat while holding it, and release the key with chat still open. Check that the existing cocoon stays active until release and that the observer sees it disappear. A fresh press in chat should leave the cocoon inactive.

Track exact JAR hashes alongside the runtime results. Successful loading shows that the plugins can enable together. Use the actual gameplay scenarios to verify that resource updates, positioning and multimedia work together under load.
