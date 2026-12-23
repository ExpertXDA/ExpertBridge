# Owner cleanup fault tests

Permanent test classes live in `core/src/test/java/dev/expertbridge/core`:

- `ServerOwnerCleanupFailureTest`
- `BridgeCleanupFailureTest`

Run with the normal `:core:test` task filtered to these two classes. In an offline workspace
with precompiled API/core classes and cached JUnit jars, the equivalent focused invocation is:

```sh
java -XX:-UsePerfData -cp "$CLASSES:$CACHED_TEST_CLASSPATH" \
  org.junit.platform.console.ConsoleLauncher execute \
  --select-class dev.expertbridge.core.ServerOwnerCleanupFailureTest \
  --select-class dev.expertbridge.core.BridgeCleanupFailureTest \
  --details summary --disable-ansi-colors
```

`CLASSES` must contain the current production API/core and these tests, not an earlier review
snapshot. No game, graphics, audio, sockets, downloads, or network endpoint is involved.
See `docs/SERVER_OWNER_CLEANUP.md` for recovery semantics and exact bounds.
