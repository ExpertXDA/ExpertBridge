# Configuration

## Paper and Leaf

The server creates `plugins/ExpertBridge/config.yml`. Set `identity.network-id` to the identifier shared by one network and `identity.server-id` to this backend's unique name. A standalone deployment can keep `standalone` as its network ID.

`client.minimum-version` and `client.recommended-version` configure compatibility notices. `client.missing-client-policy` controls what happens when the connection has no Bridge client. The default `WARN_AND_FALLBACK` permits ordinary gameplay.

| Setting | Default | Purpose |
| --- | --- | --- |
| `resources.startup-idle-ms` | `60000` | Ends an initial wait after progress stops |
| `resources.startup-watchdog-ms` | `180000` | Bounds the total initial preparation |
| `resources.coordinate-optional-server-pack` | `true` | Combines the optional pack in `server.properties` with Bridge startup on compatible Paper and Fabric builds |
| `transport.async-preparation` | `true` | Prepares eligible resources away from the owner thread |
| `transport.async-protected-dispatch` | `true` | Uses bounded scheduling for protected dispatch |

On direct Paper connections, a compatible Fabric client advertises support for moving the optional `server.properties` offer to Bridge enrollment. The offer retains its UUID, URL, hash and prompt. Required packs and connections without that capability use the normal Minecraft configuration exchange. Set `resources.coordinate-optional-server-pack` to `false` to use that exchange for the optional pack as well.

Use `resources.optional-startup-pack` to configure a separate optional play-phase offer. Set `url`, `id`, `sha1` and `prompt`. If you are migrating a pack to this setting, clear the old `resource-pack` value to avoid duplicate offers on older clients. When using this setting, a client without Bridge receives its offer after five seconds.

## Velocity

Install the Velocity build on the proxy and the Paper build on each backend. Set `proxy.enabled` and the relay secret on the backends. Configure the same secret in the Velocity plugin's `config.properties`. Keep that file and the backend secret readable by the service owner. Give every backend a unique server ID. Restart the affected processes after a coordinated update and check that switching backends retires the previous session.

## Client

The address and network ID identify the consent scope. In the ERP settings, `ui.showHud` controls download and preparation progress. A rejected or required vanilla pack keeps the Minecraft server's existing policy.
