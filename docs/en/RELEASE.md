# Release packaging

Build from a committed tree using [the build guide](BUILD.md). Keep source archives and binary archives tied to the exact commit and artifacts that were tested.

```powershell
python tools/package.py --loader neoforge --erp-standalone ../ExpertResourcePacks/fabric/build/libs/expertresourcepacks-1.2.1-fabric.jar
```

The packager writes a source ZIP from committed Git data and a binary ZIP with production Fabric, Paper, Velocity, Java SDK and Spring-chain JARs. The optional loader flag includes a built loader JAR. Passing the standalone ERP path verifies the embedded file byte for byte and adds the standalone file under `jars/erp/`. The ZIP includes the ExpertBridge license, third-party notices and Chicory license. `INVENTORY.json` lists the commit, JAR hashes and nested ERP hash. `SHA256SUMS` covers the distribution files.

Before announcing a version, verify the checksums and installation or rollback in a new profile. Record the version and hashes for each game run. Keep workspace state and lab recordings out of distribution archives.

For a stable release, use the tag `v<X.Y.Z>` and upload the standalone `expertbridge-paper-<X.Y.Z>.jar` alongside the binary archive, source archive, inventory and checksums. The updater uses the standalone asset from the published release and checks the SHA-256 reported by GitHub.

The current candidate is a development build. See [compatibility](COMPATIBILITY.md) and [third-party notices](NOTICES.md).
