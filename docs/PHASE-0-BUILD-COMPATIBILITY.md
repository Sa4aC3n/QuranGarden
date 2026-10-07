# Phase 0 build compatibility repair

Date: 2026-10-07. Status: stable API 36 candidate selected; repaired CI verification pending.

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

## Scope and verification

This compatibility change owns `gradle/libs.versions.toml`, `docs/BUILD-BASELINE.md` and this report. Root integration owns app SDK/dependency wiring and CI package installation. No supplied contract, safety gate, content approval, payload or database migration is changed by version selection. Direct aliases do not override higher transitive versions; inspect the resolved graph.

Run with Gradle 9.3.1 and the available SDK 36 in CI:

```bash
gradle --no-daemon --stacktrace :app:checkDebugAarMetadata
gradle --no-daemon :app:dependencies --configuration debugRuntimeClasspath
gradle --no-daemon --stacktrace clean testDebugUnitTest assembleDebug lintDebug
```

Once the verified wrapper is generated and checked in, use equivalent `./gradlew` commands. Record the actual resolved versions, command exits, tests/build artifacts and remote SHA. Do not suppress SDK checks or omit metadata/lint/startup tasks. Functional source remains a local draft until its earlier baseline and relevant feature tests compile and pass.

Storage acceptance additionally requires generated Room implementation availability, persisted data after reopen, child-scoped query/delete isolation and schema export; migration tests become mandatory at the first upgrade beyond the fresh schema. Playback/device acceptance remain separate from compilation.

Production must continue to fail closed while required religious content is missing or unreviewed:

```bash
gradle --no-daemon :app:preReleaseBuild
```

Record the expected provenance rejection separately from unexpected build failures. Selected POM/AAR bodies could not be fetched through the local proxy, and the repaired Android build has not yet completed at this report's creation. Catalog syntax and source research do not establish a successful build.
