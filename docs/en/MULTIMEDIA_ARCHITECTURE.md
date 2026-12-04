# Multimedia architecture

The consuming plugin owns invitations, moderation and room membership. Bridge resolves each member's available providers, grants media access and routes frames. A room can carry audio and video through separate channels with separate participant grants. The Paper game connection authenticates native Bridge media offers. The client uses the server host, the offered port, a short-lived ticket and the advertised TLS certificate fingerprint.

For a managed audio room, the router accepts PCM from native Bridge and converts SVC and Plasmo frames through their adapters. A player has one active audio provider in the router. Forwarding checks the current grants and excludes the original speaker. A spatial policy also uses server-side coordinates. An official provider keeps its own connection and client controls. Bridge's compatibility listener stands in for the server plugin when configured to do so.

Raw microphone access for a plugin is separate from playback by room members. The publisher must explicitly share raw input, and access is scoped to the active room. On removal or disconnect, revoke the participant's grants. Close the channel to end publication and close the owner when the feature or plugin shuts down. With no eligible viewer for a lane, its listener can idle and close without closing another lane.

[Developer API and frame limits](MULTIMEDIA_API.md) · [Operator setup](VOICE_COMPATIBILITY.md)
