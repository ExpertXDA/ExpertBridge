# Configuration

## Paper and Leaf

The server creates `plugins/ExpertBridge/config.yml`. Set `identity.network-id` to the identifier shared by one network and `identity.server-id` to this backend's unique name. A standalone deployment can keep `standalone` as its network ID.

`client.minimum-version` and `client.recommended-version` configure compatibility notices. `client.missing-client-policy` controls what happens when the connection has no Bridge client. The default `WARN_AND_FALLBACK` permits ordinary gameplay.

| Setting | Default | Purpose |
| --- | --- | --- |
| `resources.startup-idle-ms` | `60000` | Ends an initial wait after progress stops |
| `resources.startup-watchdog-ms` | `180000` | Bounds the total initial preparation |
| `transport.async-preparation` | `true` | Prepares eligible resources away from the owner thread |
| `transport.async-protected-dispatch` | `true` | Uses bounded scheduling for protected dispatch |

To apply an optional server pack together with plugin packs, move its settings from `server.properties` to `resources.optional-startup-pack` and restart the server. Copy the URL, UUID, SHA-1 and prompt into `url`, `id`, `sha1` and `prompt`. Clear the old `resource-pack` setting to avoid sending it twice. Keep required packs in `server.properties` so Paper can enforce them during login. Bridge offers the optional pack through Minecraft's standard resource-pack exchange. Clients without Bridge receive that offer after five seconds.

## Velocity

Install the Velocity build on the proxy and the Paper build on each backend. Set `proxy.enabled` and the relay secret on the backends. Configure the same secret in the Velocity plugin's `config.properties`. Keep that file and the backend secret readable by the service owner. Give every backend a unique server ID. Restart the affected processes after a coordinated update and check that switching backends retires the previous session.

## Client

The address and network ID identify the consent scope. In the ERP settings, `ui.showHud` controls download and preparation progress. A rejected or required vanilla pack keeps the Minecraft server's existing policy.
