# Release packaging

Build from a committed tree using [the build guide](BUILD.md). Keep source archives and binary archives tied to the exact commit and artifacts that were tested.

```powershell
python tools/package.py --loader neoforge --erp-standalone ../ExpertResourcePacks/fabric/build/libs/expertresourcepacks-1.2.1-fabric.jar
```

The packager writes a source ZIP from committed Git data and a binary ZIP with production Fabric, Paper, Velocity, Java SDK and Spring-chain JARs. The optional loader flag includes a built loader JAR. Passing the standalone ERP path verifies the embedded file byte for byte and adds the standalone file under `jars/erp/`. The ZIP includes the ExpertBridge license, third-party notices and Chicory license. `INVENTORY.json` lists the commit, JAR hashes and nested ERP hash. `SHA256SUMS` covers the distribution files.

Before announcing a version, verify the checksums and installation or rollback in a new profile. Record the version and hashes for each game run. Keep workspace state and lab recordings out of distribution archives.

For a stable release, use the tag `v<X.Y.Z>` and upload all standalone JARs written by the packager alongside the archives, inventory and checksums. This includes `expertbridge-paper-<X.Y.Z>.jar` and `expertbridge-<X.Y.Z>-<loader>.jar` for Fabric, NeoForge and Forge. The updater checks the server asset SHA-256 reported by GitHub. Client chat links use the standalone loader JARs. If you publish client downloads in a separate public repository, use the same tag and asset names there.

The current candidate is a development build. See [compatibility](COMPATIBILITY.md) and [third-party notices](NOTICES.md).
