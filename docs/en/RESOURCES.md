# Resources and readiness

A provider publishes an immutable profile with stable IDs, content digests and dependencies. Prepare the viewer's selected profile and wait for `CatalogReady` for the expected epoch, revision and owner generation. Release the selection or close the provider when finished.

- A Minecraft pack offer carries its original UUID, SHA-1 and requirement policy. Use the actual Minecraft result for `packResult`.
- A Bridge bundle uses `PreparedResourceBundle`. Validate its hash and cover each required visual, audio bank, world program or physics module in the manifest.
- `preparedForCommit` indicates input readiness for ERP. Native success is reported after Minecraft applies the pack stack. `CatalogReady` means every mandatory resource and preparation stage succeeded for the current identity.

ERP can commit ordinary and Bridge-managed resources together. A late offer may start a later native transaction. A failed apply restores the previous usable stack. An unchanged stack can retain its resources without starting another native reload.

Digests are advertised only to the client trust scope that previously approved them. Assets used by a live instance or a held resource profile retain their leases. Visuals v18 supports skin UV overlays for wide and slim player models. The overlay uses the same native body pose.

See [ResourceProfiles](../RESOURCE_PROFILES.md), the [authored catalog](../AUTHORED_MESH_CATALOG.md) and [GUI bundles](../GUI_RESOURCE_BUNDLES.md).
