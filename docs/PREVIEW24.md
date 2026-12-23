# Preview 24 preparation: NOT RELEASE

This is a source-only controlled candidate derived exclusively from the frozen full23 manifest. It is not frozen, built, installed or native-accepted. Bridge version 1.3.0-dev.39-lovs-preview.16; LovsPlayer version 0.1.29-lovs-preview.24.

## Scope
- Lovs packaged EN/RU locale data: two immutable cached maps per classloader, fresh mutable Properties returned to callers, failed loads retry. First access still performs synchronous packaged resource reading; no live TPS claim.
- Generic Bridge Profiles: private immutable-by-convention snapshots published through volatile only after atomic replacement; writeLock serializes disk writes while render-facing reads use last-good snapshot. No Lovs-specific behavior added to Bridge. Cleanup failure after successful replacement can still report an exception after publication, as before.
- Existing prepared ZIP resource hotfix remains unchanged.

## Verification and limits
Locale independent headless checks passed before integration: exact values, aliases, caller isolation, concurrent cold access, failed resource retries, focused regressions. Profiles author baseline/fixed filesystem-provider tests and independent source review passed; independent fresh runtime rerun passed against this staging Profiles source (baseline 215 blocked; fixed 216 unblocked). No integrated build/test or native acceptance is claimed.

Standalone harness sources are in tools/regression. Compile ProfilesConcurrencyHarness against built Bridge API/core classes, then run with `true <NEW_EMPTY_TEST_DIRECTORY>` for fixed code; `false` is only for the separately compiled baseline. Compile LocaleBench and run with `true <HELD_CLASSES_OR_BUILT_LOVS_JAR> <BRIDGE_JAR> <DEPENDENCY_PATHS...>`; the isolated classloader needs the actual product classes and packaged locale resources. Use bounded Java CPU2/Xmx512. These main harnesses are NOT automatically wired into Gradle/JUnit; no claim that a normal build executes them.

## Excluded
No async repository/controller/plugin integration, relationship durability changes, native presentation changes, outbound encoding/crypto pipeline, or visual presentation-clock changes are included. This candidate is NOT a demonstrated fix for burst lag or the entry-abort cause.

## Remaining acceptance
Integrated aggregate builds and regressions, actual native/gameplay and visual parity including armor/get-up/camera, all loader scenarios and source-update conflict review remain. No live host change, user-source replacement or restart is authorized by this prep step.

## Scoped lease-v3 integration
Five exact independently reviewed product files are included: generic ServerActorControl/ServerAvatars/ServerCameras reject renewal after exact expiry before registry tick; Lovs PaperTogetherBinding uses MonotonicRenewal elapsed-time cadence and renews existing PREPARING peers without issuing controls for nonexistent entries. The target is lease lifetime at 5/2 TPS, NOT visual animation speed, entry-abort diagnosis or measured native low-TPS acceptance. Expired/stopped tokens cannot revive or remove newer successor ownership in the reviewed headless cases.

Separate standalone sources under tools/regression/lease-v3 include actual registry expiry/successor tests and the binding preparation/cadence/cold fixtures. Compile their explicit source set against the exact built candidate and needed server API dependencies, with the matching local TogetherCameraLeaseTests fixture (not the legacy fixture from src/test); run with `-Drenewal.fixed=true`. These files are not claimed to be automatically invoked by the normal aggregate build.

The first frozen full24 aggregate attempt passed Bridge/Forge and 948 JUnit checks, then stopped in legacy TogetherCameraLeaseTests with NoSuchFieldException: lastRenew. The failed checkpoint/logs remain preserved. Only that legacy test fixture is migrated: injected MonotonicRenewal is armed at binding start1000ms; age3332ms stays negative, age3333ms renews, older camera expiry is tested at10001ms with the binding lease still valid. All20 role/carry/loss combinations and four cleanup-exception/successor/idempotence cases remain. Focused migrated fixture passes653 assertions against the actual compiled full24 product; the complete aggregate run with this new source identity remains pending. Product code is unchanged by this test migration.

The tools/regression/lease-v3 TogetherCameraLeaseTests.java is a helper fixture copied from the independently reviewed harness, not a standalone acceptance main to run directly (its legacy main is retained as historical helper context). Run the explicit ColdPreparationTests, PreparationRenewalTests, WallClockRenewalTests, ExpiryBeforeTickTests and SuccessorExpiryTests mains with the matching helper. The migrated registered legacy main under src/test is separately part of the full build suite.
