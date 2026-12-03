# Multimedia API

The development build of ExpertBridge 4 adds `ExpertBridgeApi.multimedia()` to standalone Paper and Leaf. Check `hasMultimedia()` before calling it so the plugin can still run with an older Bridge or with a Paper backend that has no local multimedia service.

Obtain one `Multimedia.Owner` using your plugin name. Open a channel only while there is a consumer, then grant each participant `Access` explicitly. `DIRECT` and `BROADCAST` require an explicit audience. `SPATIAL` additionally checks the players' server-side dimension and distance. A programmatic source in a spatial channel must supply its server-side position before publishing.

```java
var owner = bridge.multimedia().owner(plugin.getName());
var room = owner.open(new Multimedia.Policy(
        Multimedia.Format.PCM_16K_MONO, Multimedia.Routing.DIRECT,
        Multimedia.Category.SPEECH, 0, 1));
room.access(recipientId, new Multimedia.Access(false, true));
var source = room.source();

// From the playback task, after the recipient has negotiated its transport.
source.publish(new Multimedia.Frame(Multimedia.Format.PCM_16K_MONO, sequence, pcmFrame));

// When the feature ends, release all rooms and streams belonging to this owner.
owner.close();
```

In a live session, retain the handles while sending. Use monotonically increasing sequence numbers. Each PCM frame contains 640 bytes of signed little-endian mono audio at 16 kHz, representing 20 ms. The JPEG format accepts up to 192 KiB per frame. The Bridge viewer accepts frames up to 1280 × 720.

`subscribe` receives programmatic publications and microphone PCM only when the Bridge client has explicitly enabled sharing with the channel owner. Callbacks run on the publishing thread. Queue slow work and schedule world access on the server thread. Closing a source or channel revokes delivery. The owner is released when the consuming plugin is disabled.

Native audio and video use independent TLS 1.3 connections. The certificate fingerprint and short-lived ticket travel over the authenticated Bridge control lane for the current game session. Clients connect back to the game connection's host. Open the configured TCP ports only for the media you use. Native SVC and Plasmo compatibility use their own UDP ports. `/expertbridge multimedia` shows listener status.

External adapters use the official SVC or Plasmo server plugin when present. The original clients handle their own microphone settings. Bridge chooses a compatible audio provider for the managed route. `AUTO` uses SVC before Plasmo when both are available. The Bridge client can change its preference in **ExpertBridge controls → Advanced → Audio and video**. Native microphone access requires a local toggle and a Minecraft push-to-talk binding. Sharing the game view also requires a local action.

The development verification record identifies which loader, provider and media scenarios ran on production-form JARs.
