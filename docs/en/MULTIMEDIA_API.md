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

`subscribe` receives programmatic publications. Live microphone PCM additionally requires the player's explicit permission for the channel owner. On the Bridge client, use **Raw mic access** in the active room. Players using Simple Voice Chat or Plasmo Voice can run `/expertbridge voice-share` to see the selected room and its owning plugin. `/expertbridge voice-share allow <room ID>` gives that plugin access to their PCM in that room. `/expertbridge voice-share off` revokes it. Changing the provider connection or losing publishing access clears permission. Audio captured before consent stays unavailable to subscribers. Callbacks run on the publishing thread. Queue slow work and schedule world access on the server thread. Closing a source or channel revokes delivery. Bridge releases the owner when the consuming plugin is disabled.

Update a viewer's grants and excluded player publishers together with `channel.access(viewerId, access, excludedPublishers)`. Exclusions affect the selected players in that channel, and an empty set clears them. The relay discards queued frames from the previous policy for that viewer. A compatible video client also removes the excluded source from its cache and any open view. Older video clients clear the channel's cached pictures through a receive-grant refresh. Other viewers and programmatic sources retain access.

Use `channel.videoAccess(player, access, allowedInputs, excludedPublishers)` to grant camera, screen and other client publications independently. The server checks the declared kind on every frame. A client that only supports untyped video can publish while all kinds are permitted. Restricting the grant drops stale queued frames and clears that publisher’s cached picture. A permitted stream continues on its next frame. Capture devices and pixels are local to the client, so this grant cannot attest the physical source.

Native audio and video use independent TLS 1.3 connections. The certificate fingerprint and short-lived ticket travel over the authenticated Bridge control lane for the current game session. Clients connect back to the game connection's host. Open the configured TCP ports only for the media you use. Native SVC and Plasmo compatibility use their own UDP ports. `/expertbridge multimedia` shows listener status.

External adapters use the official SVC or Plasmo server plugin when present. The original clients handle their own microphone settings. Bridge chooses a compatible audio provider for the managed route. `AUTO` uses SVC before Plasmo when both are available. The Bridge client can change its preference in **ExpertBridge controls → Advanced → Audio and video**. In **Voice devices**, select the microphone and push-to-talk or voice activation. Push-to-talk uses the Minecraft Controls binding. Voice activation has a configurable input threshold and hold time. Enable microphone capture separately for each game connection. The Bridge microphone stays available in a remote live-video view opened by a local button press. Typing in a remote field suspends capture. The microphone test measures the signal locally. The output test uses the device selected in Minecraft's sound settings.

While a Bridge-managed voice route is active, Bridge hands microphone capture to the selected provider. With SVC and Plasmo installed together, switching between them first pauses the provider you are leaving. Switching away from Bridge releases its microphone before resuming an external client. When the managed route ends, paused external clients regain their own capture on the same connections. This preserves their input and mute settings. Native Bridge capture still requires a publishing grant and local permission.

**Voice devices** also has individual switches for noise suppression, echo cancellation and automatic gain. They start off. The switches configure the built-in Bridge microphone. Echo cancellation uses Bridge's played audio as its reference and keeps its timing continuous through gaps in incoming audio. When automatic gain is off, echo cancellation uses bounded level compensation to keep quiet speech audible. With local processing enabled, authorized PCM subscribers receive the resulting uncompressed voice frames. If the processing library fails to load, the microphone continues in its ordinary mode and the device screen shows the failure.

**Choose video source** lists Minecraft, available monitors and Windows application windows. Windows cameras require a local FFmpeg executable with DirectShow support on PATH. Select the granted video room and a 720p30 or 1440p60 profile, then select **Start sharing**. The client shows the room identifier. Previewing a monitor, window or camera displays one frame locally without sending it. Select **Stop sharing** to end capture without leaving the audio room. A single source can be shared at a time. Window capture uses the selected application's client area. The client stops on loss of publishing permission or connection. Video capture publishes no application audio.

Monitor detection and capture run in a separate Java process. Unplugging or reconfiguring the selected display stops the share.

On Windows, Bridge also uses Windows Graphics Capture for the selected window or monitor when the local FFmpeg build supports `gfxcapture` and NVENC. This path sends the GPU frame directly to the encoder. Bridge falls back to regular capture when this path is unavailable.

While sharing, the quality button beside **Stop sharing** switches between 720p at up to 30 FPS and 1440p at up to 60 FPS in the same room. The selected source and its permission stay in effect. A DirectShow camera may pause briefly while its capture process switches profiles.

The client creates `config/expertbridge/video.properties` in the game directory when you first open the screen-sharing settings. For the `standard` and `high` profiles, set `width`, `height`, `fps` and `bitrate-kbps`. For example, set `high.fps=60` and `high.bitrate-kbps=18000`. Restart the client to load changes. The limits are 2560×1440, 60 FPS and 22 Mbps. Actual frame rate depends on the source, encoding, network and the viewer's game frame rate.

The selected profile is the quality limit for that share. If the video send queue stays full or the network stops accepting frames promptly, Bridge lowers video quality to the standard profile or to 180p (up to 4 FPS) and returns toward the selected profile once sending stabilizes. The quality button shows both the selected and current resolution when they differ. Audio has its own connection and the share stays in the same room.

**Expand video** opens a grid of up to four received streams. Click a stream to focus it, and click it again to return to the grid. The viewer removes revoked and expired streams. With an already enabled native microphone, you can speak while the expanded viewer is open.

**Watch in game** keeps the focused stream as an overlay while you play. Open Audio and video again to close the overlay. It disappears when the stream ends or your access is revoked.


Bridge can negotiate H.264 for player capture when the publisher and connected receivers have a compatible local FFmpeg installation on `PATH`. NVENC encodes independent frames and NVDEC decodes them when available. The sender and viewer can fall back to software H.264. When a participant needs JPEG, the sender falls back to JPEG at up to 720p30. These changes keep the same channel, capture permissions and video surfaces. Use `-Dexpertbridge.video.software-decoder=true` to select software decoding. Plugins still open a `JPEG` video policy and send JPEG from programmatic sources.

Select the audio and video status button in Bridge controls to open **Media diagnostics**. It lists the available providers, selected local devices and each native link's state. An external provider keeps control of its own microphone settings. The incoming and outgoing rates count media payload bytes on that client over roughly one second. They exclude TLS overhead and external voice traffic. Active video shows the last received or sent codec. A connection failure keeps its status until the next offer or a server or session reset.

## Live video in a window or HUD

Use a schema 34 window or HUD with a presentation-only node. Pass the active channel ID and, when you want a specific stream, its publisher UUID or programmatic source ID. Omitting the source selects the first available stream in that channel. Check the player's UI capability before opening the document.

~~~java
var video = UiNodes.node("room-video", UiDocument.Kind.LIVE_VIDEO)
        .at(8, 8)
        .size(144, 81)
        .text("Waiting for video")
        .liveVideo(new UiLiveVideo(channel.id(), source.id()))
        .build();
var hud = new UiDocument(new ActionId("myplugin:video"), 34, video, UiDocument.Surface.HUD);
~~~

A viewer needs receive access to the channel for both the window and the HUD. The node displays its text before the first frame and after the stream expires or access is revoked. Showing it never starts a camera, a screen share or a microphone. The client decodes visible streams off the render thread. Close the UI session when the viewer leaves and close the channel when its owner no longer needs it.

A schema 35 window can opt in to floating playback with `new UiLiveVideo(channel.id(), source.id(), true)`. The client can keep an already visible and authorized stream in a small overlay when the window closes. Opening that video inline again replaces the overlay. Closing the channel or revoking receive access ends playback.

Try /bridgemedia hud <player> with the visual-examples plugin to see the SDK's programmatic video source.

## Live video on blocks

Attach a screen to an existing JPEG channel. Pass the lower-left backing block as seen from the front, then the face, width and height in blocks.

~~~java
var placement = new Multimedia.BlockScreen("minecraft:overworld", 10, 64, 20,
        Multimedia.ScreenFace.SOUTH, 3, 2);
var screen = channel.screen(placement, source.id());
// When the screen is removed:
screen.close();
~~~

The client fits the video to the rectangle, preserves its aspect ratio and uses the world's depth buffer. Viewers need receive access to the channel and a client that supports block screens. Near the front of the screen, within 64 blocks of its center, the client can show video while the backing faces form a loaded rectangle on the configured plane. For a thinner block, pass its outward depth as the last constructor argument. The default `1` is the outer face of a full block. A null source selects the first visible publisher. Closing the channel or revoking access removes the screen from the affected client. The placement shares the channel's existing transport and starts no capture device.

With the visual-examples plugin installed, look at the lower-left face of a wall and run `/bridgemedia screen <player> 3 2`. `/bridgemedia screen <player>` uses one block. The example plays a short clip. A consuming plugin can save its own placements and recreate them when it opens its video channels.

The development verification record identifies which loader, provider and media scenarios ran on production-form JARs.

On an isolated server, install the visual-examples plugin to try the compiled media SDK example. Use /bridgemedia clip <player> for a JPEG source, /bridgemedia tone <player> for direct audio, /bridgemedia spatial <player> for a source anchored three blocks from the listener, and /bridgemedia room <viewer> <publisher> for an explicitly granted video room and two-way voice. /bridgemedia stop closes the current example.

UI schema 36 adds `UiVoiceParticipant(channel, player)`. A window can show the received speech activity and a local level slider for that player. The control requires a native audio receive grant for the channel. The gain applies to that player’s speech on the receiving client, across calls and proximity. It is saved locally. The control accepts no server action. Use **Player levels** in Bridge audio and video settings for recently heard players and the optional voice HUD.

## Video on an authored mesh

Place a Visuals instance with a model node backed by a registered `VisualMesh` asset. Bind the instance UUID and node key to a JPEG channel.

```java
var binding = channel.meshScreen(
        new Multimedia.MeshScreen(instance.id(), "panel"), source.id());
```

The client samples video using the authored mesh UVs and keeps the model's pose, animations, lighting, tint and depth rules. A viewer without a live frame or receive grant sees the original texture. Use a null source to select the first visible publisher. Closing the binding restores the original texture. Close the binding when removing the instance. Older clients keep using the authored texture.

Try `/bridgemedia mesh <viewer> [observer]` in visual-examples. The second player sees the same trapezoid with its authored texture. `/bridgemedia mesh-off` detaches the video while leaving the mesh in the scene.

## Delegated microphone processing

A speech channel owner can name a server plugin in `Channel.speechDelegates`. That plugin opens its own multimedia owner and registers a single `Owner.observeSpeech` callback. A microphone frame reaches the delegate when the channel authorizes publishing, the player shares raw microphone audio for the current room, and the delegate records the player's separate opt-in through `Owner.speechConsent`. The router sends signed 16 kHz mono PCM and clears the observer's grant on disconnect. Program audio and video use their original channel subscriptions. Keep game logic on the owning server thread.

For server gameplay and similar speech features, a channel owner can instead use `Channel.speechProcessors` for its explicitly configured plugin names. Each processor sets `Owner.speechEligible` while its feature applies to that player. This delivers the player's transmitted speech to the processor without a separate raw-sharing prompt. Mute, publish access, provider selection and disconnection still apply. Tell players which server features process speech. This route does not authorize ordinary channel subscriptions.
