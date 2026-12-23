# Configuration

## Paper and Leaf

The server creates `plugins/ExpertBridge/config.yml`. Set `identity.network-id` to the identifier shared by one network and `identity.server-id` to this backend's unique name. A standalone deployment can keep `standalone` as its network ID.

`client.minimum-version` and `client.recommended-version` configure compatibility notices. `client.missing-client-policy` controls what happens when the connection has no Bridge client. The default `WARN_AND_FALLBACK` permits ordinary gameplay.

`/expertbridge download` opens the client download choices. Paper and Leaf highlight a recognized client loader, and `/expertbridge download all` shows all available links. Stable server builds link to the matching client JARs in `client.download-repository`. Use a public GitHub repository for downloads accessible to every player. Set `client.download-links.fabric`, `client.download-links.neoforge` or `client.download-links.forge` to override a link with an HTTPS download, including for development builds.

On Paper and Leaf 1.21.11, set `client.required: true` to require ExpertBridge 5.0.0 or newer for gameplay. The server blocks gameplay input while it checks the client version. Clients with a missing or outdated mod see a native Minecraft dialog with two buttons, Download ExpertBridge and Leave server. Escape cannot close the dialog. The leave button disconnects immediately, and the server disconnects players who are still waiting 30 seconds after the dialog opens. This mode is disabled by default.

Set `client.required-download-url` to a single HTTPS link to the mod or modpack. An empty value uses the GitHub release for the server plugin's version in `client.download-repository`. If that release is unpublished, set a link players can access before enabling the requirement.

## Server plugin updates

Bridge checks the official GitHub Releases at startup and every six hours. It offers only published stable versions newer than the running plugin. The console logs an available update and operators get a clickable release link when they join. Operators and the console can also use `/expertbridge update check` and `/expertbridge update install`. To install manually, download the Paper JAR from the link and put it in the server's plugin update folder before restarting.

| Setting | Default | Purpose |
| --- | --- | --- |
| `updates.enabled` | `true` | Check GitHub for server updates |
| `updates.auto-install` | `false` | Download and stage the verified server JAR for a normal restart |
| `updates.notify-operators` | `true` | Send availability and restart notices to operators on join |
| `updates.announce-installed` | `true` | Send players the matching client release after a server upgrade |

The updater needs a standalone Paper JAR with GitHub's SHA-256 digest and a compatible plugin API version. If staging is unavailable, the release page is still available for manual installation. A private release repository requires `EXPERTBRIDGE_GITHUB_TOKEN` in the server process environment with read access to repository contents. Players need their own GitHub access to open private release links.

## Resources and transport

| Setting | Default | Purpose |
| --- | --- | --- |
| `resources.startup-idle-ms` | `60000` | Ends an initial wait after progress stops |
| `resources.startup-watchdog-ms` | `180000` | Bounds the total initial preparation |
| `resources.coordinate-optional-server-pack` | `true` | Combines the optional pack in `server.properties` with Bridge startup on compatible Paper and Fabric builds |
| `transport.async-preparation` | `true` | Prepares eligible resources away from the owner thread |
| `transport.async-protected-dispatch` | `true` | Uses bounded scheduling for protected dispatch |

On direct Paper connections, a compatible Fabric client advertises support for moving the optional `server.properties` offer to Bridge enrollment. The offer retains its UUID, URL, hash and prompt. Required packs and connections without that capability use the normal Minecraft configuration exchange. Set `resources.coordinate-optional-server-pack` to `false` to use that exchange for the optional pack as well.

Use `resources.optional-startup-pack` to configure a separate optional play-phase offer. Set `url`, `id`, `sha1` and `prompt`. If you are migrating a pack to this setting, clear the old `resource-pack` value to avoid duplicate offers on older clients. When using this setting, a client without Bridge receives its offer after five seconds.

## Multimedia in 4.0

Standalone Paper and Leaf can disable the entire multimedia service with `multimedia.enabled: false`. Set `multimedia.audio` or `multimedia.video` to `false` to disable one medium. See [voice compatibility](VOICE_COMPATIBILITY.md) for provider modes, ports and ExpertChat setup.

## Velocity

Install the Velocity build on the proxy and the Paper build on each backend. Set `proxy.enabled` and the relay secret on the backends. Configure the same secret in the Velocity plugin's `config.properties`. Keep that file and the backend secret readable by the service owner. Give every backend a unique server ID. Restart the affected processes after a coordinated update and check that switching backends retires the previous session.

Bridge protects every secret-bearing configuration before loading it. On POSIX filesystems it enforces `0700` on dedicated Paper and Velocity data directories and `0600` on their configuration files and the native backend properties file; on other supported filesystems it requires an exact owner-only ACL. Existing files owned by the service account are tightened in place. Before upgrading, replace symlinked configurations with regular files and make the service account their owner. Startup refuses a linked or non-regular configuration, another owner's file, or a filesystem where owner-only access cannot be verified.

## Client

The address and network ID identify the consent scope. In the ERP settings, `ui.showHud` controls download and preparation progress. A rejected or required vanilla pack keeps the Minecraft server's existing policy.
