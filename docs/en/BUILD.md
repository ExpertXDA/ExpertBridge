# Build, verification and rollback

Use Java 21, the checked-in Gradle 9.2.1 wrapper and Python 3. Place ERP 1.2.1 in the adjacent `ExpertResourcePacks` checkout. You can point Gradle at another directory with `-PerpSource=<path>`. To build against the standalone ERP JAR, verify its SHA-256 against the release inventory and pass `-PerpArtifact=<jar>`. Gradle uses the ERP API from that JAR and includes the same file in the Fabric release.

```powershell
python tools/fetch-dependencies.py
.\gradlew.bat :api:jar :core:test :paper:test :velocity:test :fabric:test :paper:jar :velocity:jar :fabric:remapJar :visual-examples:jar
python -m unittest discover -s tools/tests -p "test_*.py"
```

On Linux use `./gradlew`. The dependency script verifies pinned SHA-256 values before Gradle uses compile-only platform libraries. Add `:neoforge:jar` for NeoForge. Forge has its own wrapper in `forge`. See [compatibility](COMPATIBILITY.md) for native verification scope.

Before upgrading, keep the current server and client JARs, proxy settings and a copy of the active configuration. Stop the affected processes, replace the matching set and check the connection, resources and gameplay on a test profile. Keep the previous set until the new one passes.

For rollback, stop the affected processes and restore that set and configuration. Restore standalone ERP if the previous client used it. An absent local cache triggers downloads. See [release packaging](RELEASE.md) for the production inventory.
