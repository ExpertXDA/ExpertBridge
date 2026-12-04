# Authored mesh catalog

`Visuals.prepareMeshCatalog(namespace, bundle)` accepts a `PreparedResourceBundle` on a worker and returns immutable visual definitions, their exact mesh dependencies, and hashes. The owning thread registers resources and displays instances through the regular `Visuals` API.

An archive with authored definitions has a root `manifest.tsv`. Each UTF-8 line contains four tab-separated fields.

1. The visual definition's `ActionId`.
2. The mesh's `ActionId` in the same namespace.
3. The SHA-256 digest of the `.mesh` entry.
4. The `VisualResourceHash` of the definition with the specified mesh dependency hash.

`mesh/<SHA-256>.mesh` stores `VisualMeshCodec` data. `asset/<VisualResourceHash>.asset` stores `VisualWire.Define` with `epoch=0`, `sequence=0`, and `sentMillis=0`. Extra mesh entries still consume archive and native residency budgets. A manifest entry binds one definition to one mesh. Bundles without the manifest and `.asset` entries remain supported.

Bridge validates identifiers, ownership, and hashes before resource installation. After successful GPU warmup, the session pins the prepared definitions. A session reset releases the pins. A replacement bundle repeats staging and warmup for its new hash.

Track ERP commit, the response to a vanilla resource pack offer, `resourceReady`, and mesh catalog readiness separately. `catalogReady(viewer, namespace, bundleHash)` applies to the exact bundle. A gameplay profile may also depend on specific vanilla packs, clips, world programs, and physics modules.
