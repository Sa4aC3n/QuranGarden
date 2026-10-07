# Phase 0 build compatibility repair

Date: 2026-10-07. Status: stable API 36 matrix passed AAR metadata, baseline compilation, model tests, startup verification and debug assembly; lint repair remains open.

Starting local SHA: `44fa65cdbf58e5e8954c00868bc63bf7d73a3419`. The worktree contains the existing uncommitted Phase 0 snapshot and ongoing functional drafts; no reset or clean was performed. The recorded build-repair snapshot after the earlier SDK 37 attempt is `54cdf3cb1e676248a94f9ca990e9da3239568482`.

## Failure and minimum repair

CI run `37542833573` failed `:app:checkDebugAarMetadata`: BOM 2026.09.00 resolved Compose 1.12.1 artifacts requiring compileSdk 37, while the application compiled against 36. Raising compileSdk to 37 then failed SDK installation because `platforms;android-37` was unavailable in that CI environment's stable inventory. These failures supersede the initial documentation-only selection; they do not prove API 37 is unavailable in every environment.

Restore compileSdk 36 and the available platform package, preserving targetSdk 36, AGP 9.1.1, Gradle 9.3.1, Kotlin/Compose compiler 2.2.10, app ID, one WorkManager initialization strategy and all existing gates. Select BOM 2026.03.01 and WorkManager 2.11.2; retain Activity 1.13.0. Add coordinated Room/Lifecycle/coroutines/player/test catalog entries for separately audited functional drafts without treating those features as compiled or complete.

## Primary source evidence

[Google's ComposeStarter catalog](https://github.com/android/wear-os-samples/blob/main/ComposeStarter/gradle/libs.versions.toml) selects BOM 2026.03.01, Activity 1.13.0 and Compose UI tests 1.10.6; its [app configuration](https://github.com/android/wear-os-samples/blob/main/ComposeStarter/app/build.gradle.kts) uses compileSdk 36. [Compose notes](https://developer.android.com/jetpack/androidx/releases/compose-ui#1.10.6) confirm the March 25, 2026 stable 1.10.6 maintenance release. These establish a primary API 36 pairing example. The sample uses newer Kotlin, so Kotlin 2.2.10 compatibility still requires this project's real compile gate.

BOM 2026.04.01 maps to Compose 1.11.0, rather than 1.10.5. The April release was not independently established as API 36-incompatible; this repair deliberately uses the established 1.10 maintenance line. No exact highest compatible BOM is claimed without its complete AAR/Kotlin evidence.

[WorkManager 2.11.2](https://developer.android.com/jetpack/androidx/releases/work#2.11.2) is the March 25 stable maintenance patch. The later 2.12.0 transitive graph was not independently confirmed for this baseline and is deferred. [Activity 1.13.0](https://developer.android.com/jetpack/androidx/releases/activity#1.13.0) dates to March 11, correcting the original build document's September description.

[Room 2.8.5](https://developer.android.com/jetpack/androidx/releases/room) is stable as of September 9, 2026. Its documented language/minimum-SDK requirements fit Kotlin 2.2.10/minSdk 26, while exact AAR metadata and mixed Java/Kotlin processor integration remain unverified. Java-only annotated store declarations must actually compile and instantiate the generated database; official mixed-module guidance favors KSP.

The catalog supplies Lifecycle 2.9.4, Coroutines Android/test 1.10.2, Room testing, AndroidX Test core 1.7.0 and Robolectric 4.16.1. [Robolectric SDK 36 tests](https://github.com/robolectric/robolectric/releases/tag/robolectric-4.16) require JDK 21. Explicit SDK 35 database fixtures can run on JDK 17 and do not prove API 36 runtime behavior. [Media3 1.8.0](https://developer.android.com/jetpack/androidx/releases/media3#1.8.0) has an [Apache 2.0 software license](https://github.com/androidx/media/blob/1.8.0/LICENSE); recitation recordings require separate source/rights approval.

[Preferences DataStore 1.2.1](https://developer.android.com/jetpack/androidx/releases/datastore#1.2.1) is the March 11, 2026 stable patch. Its documented Kotlin 2.0 language floor fits Kotlin 2.2.10. The catalog uses `androidx.datastore:datastore-preferences`, preserving stable delegate APIs; 1.3 alpha builder/encryption changes are not selected. Exact Android AAR metadata remains a CI acceptance condition, rather than an inferred API 36 guarantee. [AndroidX Test stable versions](https://developer.android.com/jetpack/androidx/releases/test) confirm runner 1.7.0, ext JUnit 1.3.0 and Espresso 3.7.0; Compose UI testing follows the production BOM.

## Scope and verification

This compatibility change owns `gradle/libs.versions.toml`, `docs/BUILD-BASELINE.md`, this report and the Android verification workflow. Root integration owns app SDK/dependency wiring and test implementation. No supplied contract, safety gate, content approval, payload or database migration is changed by version selection. Direct aliases do not override higher transitive versions; inspect the resolved graph.

Run with Gradle 9.3.1 and the available SDK 36 in CI:

```bash
gradle --no-daemon --stacktrace :app:checkDebugAarMetadata
gradle --no-daemon :app:dependencies --configuration debugRuntimeClasspath
gradle --no-daemon --stacktrace clean testDebugUnitTest assembleDebug lintDebug
```

Once the verified wrapper is generated and checked in, use equivalent `./gradlew` commands. Record the actual resolved versions, command exits, tests/build artifacts and remote SHA. Do not suppress SDK checks or omit metadata/lint/startup tasks. Functional source remains a local draft until its earlier baseline and relevant feature tests compile and pass.

The workflow now exports the official wrapper after successful baseline gates. [Gradle's published checksums](https://gradle.org/release-checksums/) record binary ZIP SHA-256 `b266d5ff6b90eada6dc3b20cb090e3731302e553a27c5d3e4df1f0d76beaff06` and wrapper JAR SHA-256 `b3a875ddc1f044746e1b1a55f645584505f4a10438c1afea9f15e92a7c42ec13` for 9.3.1. CI checks the distribution hash against its HTTPS `.sha256` endpoint, sets `distributionSha256Sum` through the real wrapper task, verifies the generated JAR, runs the generated launcher, and uploads all four wrapper files with checksums. No wrapper binary has been fabricated locally.

Unit-test XML/HTML and lint reports upload with `always()`, including failed builds. The dependent API 35 x86_64 Google APIs emulator job compiles using installed SDK 36/JDK 17/Gradle 9.3.1 and runs `connectedDebugAndroidTest` with animations disabled. Its script preserves the Gradle exit status while collecting app flow screenshots and logcat before emulator shutdown; diagnostics cannot convert a failing test run to success. Device reports and available screenshots upload even on failure. Actual workflow execution is still required before reporting device-flow success.

Storage acceptance additionally requires generated Room implementation availability, persisted data after reopen, child-scoped query/delete isolation and schema export; migration tests become mandatory at the first upgrade beyond the fresh schema. Playback/device acceptance remain separate from compilation.

## Actual repaired baseline result

[Android baseline run 37584652282](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37584652282) at SHA `bf6ee51973896a53f6c4fcfc9014dc666f5e3032` installed SDK 36 successfully and passed safety fixtures/source checks. The normal Gradle invocation passed `checkDebugAarMetadata`, baseline application Kotlin compilation, `core:model:test`, merged-manifest startup verification and `assembleDebug`. It then failed `lintDebug` with 15 errors. The first printed finding was `OldTargetApi` at `app/build.gradle.kts:13` for targetSdk 36; the prior workflow did not preserve failed-run reports, so the remaining findings were not available in its job log. The updated workflow prints the complete lint text report on failure and uploads reports with `always()` to expose concrete fixes on the next run. No lint baseline, check suppression or version override was introduced here.

This result validates the earlier baseline's resolved API 36 dependency graph and compile step, not the separately integrated functional dependencies or tests: the baseline job explicitly logged app unit tests as `NO-SOURCE`. The content-block confirmation step was skipped after the lint failure; wrapper export and API 35 device flow also have not executed. A debug APK was assembled but not exported by that earlier failed workflow.

Production must continue to fail closed while required religious content is missing or unreviewed:

```bash
gradle --no-daemon :app:preReleaseBuild
```

Record the expected provenance rejection separately from unexpected build failures. Selected POM/AAR bodies could not be fetched through the local proxy. The repaired baseline's actual metadata/compile/assembly success is recorded above; full build verification is still blocked by lint, and newly added DataStore/Room/player/device-test dependencies require their own actual run. Catalog syntax and source research alone do not establish those successful builds.
