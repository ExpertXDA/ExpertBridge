# Contributing

Use Java 21 and the checked-in Gradle wrapper. [Build and verification](docs/ru/reference/BUILD_UPDATE.md) lists the dependencies and commands.

Keep protocol and gameplay changes separate from mechanical refactors. Cover reset, cancellation and reconnection when changing owner state or a cache. Changes that affect what players see or hear need a native client run with automatically recorded evidence.

The `api` module defines the Java integration surface. The `core` module owns platform-neutral protocol, state and budgets. Platform entry points belong in `paper`, `velocity` or the appropriate client loader.

Keep credentials, generated files and lab captures outside the Git index. Use the private channel in [SECURITY.md](SECURITY.md) for security reports.
