# ExpertBridge configuration

## Paper and Leaf

After the first start, review `plugins/ExpertBridge/config.yml`. `identity.network-id` identifies the network and `identity.server-id` identifies the backend. A standalone server can use `standalone`. `client.minimum-version` and `recommended-version` control update warnings, and `missing-client-policy` controls what happens when the client mod is absent.

`resources.startup-idle-ms` closes initial catalog enrollment after inactivity. `resources.startup-watchdog-ms` limits the overall readiness wait. Preparation, native resource application, and CatalogReady are separate states. `transport.async-preparation` and `transport.async-protected-dispatch` govern resource preparation and protected delivery.

`/expertbridge resources <player>` reports negotiated capabilities and resource state. `/expertbridge physics` reports objects, queues, and work counters. Diagnostics require Bridge's administrative permission.

## Velocity

Install the Velocity JAR in the proxy's `plugins` directory and the Paper JAR on each backend. Enable `proxy.enabled` on the backends and configure the shared secret for the proxy and backends. Configuration files containing the secret must be accessible only to the process owner. Use a unique `server-id` for each backend and a common `network-id` and consistent trust settings. Restart the proxy and affected backends and verify a server switch with a separate test profile.

## Fabric and ERP

The client remembers consent for an address and network ID. Bundled ERP handles vanilla resource packs on servers without Bridge. The ERP setting `ui.showHud` controls the transfer and preparation indicator. See [ResourceProfiles](../../ru/reference/RESOURCE_PROFILES.md) for the catalog readiness contract.
