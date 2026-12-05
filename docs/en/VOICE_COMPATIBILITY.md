# Voice compatibility in 4.0

Install the Paper JAR on standalone Paper or Leaf. A managed call can include an ExpertBridge 4 client, an SVC client and a Plasmo Voice client. Each player uses their own client's microphone, mute and volume controls. Clients with only SVC or Plasmo can join the audio call. Video requires a compatible Bridge client and access to its video channel.

| Setting | Effect |
| --- | --- |
| `multimedia.simple-voice-chat: AUTO` | Use the installed SVC server plugin, or Bridge's SVC compatibility listener when the server plugin is absent |
| `multimedia.plasmo-voice: AUTO` | Use the installed Plasmo server plugin, or Bridge's Plasmo compatibility listener when the server plugin is absent |
| `EXTERNAL` | Enable this provider only when its official server plugin is present |
| `NATIVE` | Use Bridge's compatibility listener. If the official plugin owns the same channels, Bridge skips the listener |
| `DISABLED` | Disable this provider in Bridge |
| `multimedia.native.svc-groups: true` | Enable stock SVC groups on Bridge 4.0.1's compatibility listener |

With ExpertChat proximity voice, enable `bridge-proximity: true` in `calls.yml` so players using SVC can connect and open the stock **Group** menu. These groups accept SVC clients. Use `/call group` for calls across voice providers.

In `config.yml`, `multimedia.native.bind-address` defaults to `0.0.0.0`. The native Bridge client uses TCP `25566` for audio and TCP `25567` for video. The compatibility listeners use UDP `24454` for SVC and UDP `24455` for Plasmo. With official server plugins, use their configured UDP ports. `audio-public-port` and `video-public-port` under `multimedia.native` are for TCP port forwarding. `/expertbridge multimedia` reports which listeners are running, and `multimedia.idle-seconds` controls when an unused Bridge listener closes.

In ExpertChat, set `provider: auto` in `calls.yml` to choose Bridge when its multimedia service is available and SVC otherwise. Set `bridge-proximity: false` to keep the managed proximity module off while allowing calls. `bridge-video` controls video grants. Players can start a private group with `/call group`, invite with `/call invite <player>` and join with `/call accept`. Server moderators can apply `CALL_MUTE` to remove a player from the call and prevent rejoining while the restriction is active.

In the Bridge client, enable the mic for the current game connection and select the input and activation mode in **ExpertBridge controls → Advanced → Audio and video → Voice devices**. For other clients, use their voice settings. See the [Multimedia API](MULTIMEDIA_API.md) for raw PCM permission and [configuration](CONFIGURATION.md) for installation and updates.
