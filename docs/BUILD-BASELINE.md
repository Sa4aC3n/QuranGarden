# Build baseline decisions

Date checked: 2026-10-07. The original Compose matrix failed the actual CI metadata check against API 36; the attempted API 37 SDK installation also failed in that CI environment. This repaired stable API 36 candidate must pass the normal metadata/build/test/lint gates. See `PHASE-0-BUILD-COMPATIBILITY.md` for the evidence and remaining checks.

| Component | Selected | Reason |
| --- | --- | --- |
| Android Gradle Plugin | 9.1.1 | Retained official pair: Gradle 9.3.1, Build Tools 36.0.0, JDK minimum 17 and built-in Kotlin 2.2.10; supports API 36. |
| Gradle | 9.3.1 | Matching AGP requirement. CI bootstrap exists; checked-in wrapper generation remains pending a completed toolchain run. |
| Kotlin and Compose compiler plugin | 2.2.10 | Matches AGP built-in Kotlin; no separate kotlin-android plugin. Pure JVM module uses kotlin-jvm. |
| Compose BOM | 2026.03.01 | Stable March maintenance line (Compose 1.10.6). Google's ComposeStarter sample pairs this BOM and UI test 1.10.6 with compileSdk 36. Replaces the API 37-requiring 2026.09.00 graph; actual project compilation remains required. No claim that every later BOM is incompatible. |
| Activity Compose | 1.13.0 | Retained March 11, 2026 stable release; Google's same API 36 sample selects it. Corrects the original document's September date. |
| WorkManager | 2.11.2 | March 25, 2026 stable maintenance release selected in place of the uncertain newer 2.12.0 graph. Plain Application/default AndroidX Startup only. |
| Room runtime/ktx/compiler/testing | 2.8.5 | September 9, 2026 stable maintenance patch. Room 2.8 requires minSdk 23 and Kotlin language 2.0+; all coordinates share one version. Javac processing and exact AAR metadata remain actual build checks. |
| Lifecycle runtime/viewmodel Compose | 2.9.4 | September 17, 2025 stable release, including the Compose compiler application fix; Kotlin language minimum 2.0. Direct requests do not force higher transitive dependencies down. |
| Coroutines core/Android/test | 1.10.2 | Existing stable version retained consistently across JVM contracts, Android dispatcher and tests. |
| Media3 ExoPlayer | 1.8.0 | July 30, 2025 stable software, Apache 2.0. This does not approve any external recitation recording rights. |
| JUnit / Robolectric / AndroidX Test core | 4.13.2 / 4.16.1 / 1.7.0 | Stable JVM/database test dependencies. Robolectric API 36 runtime tests require JDK 21; explicit SDK 35 database fixtures can run on JDK 17 and verify that narrower runtime. |
| JVM bytecode | 17 | Matching Java/Kotlin targets. AGP runs on JDK 17+; actual Robolectric SDK 36 execution requires JDK 21. |
| compileSdk / targetSdk | 36 / 36 | Meets documented new-app submission target as of 2026-10-06; recheck at actual store release. |
| minSdk | 26 | Initial coverage decision (Android 8+) simplifying Java time support; no claim all device acceptance checks passed. |
| applicationId | com.qurangarden.app | Selected baseline identifier; debug suffix .debug. No external account/service/signing configured. Ownership/availability must be checked before store integrations, then kept stable. |

Official references:

- [AGP 9.1.1 compatibility](https://developer.android.com/build/releases/agp-9-1-0-release-notes)
- [Built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin)
- [Compose BOM](https://developer.android.com/develop/ui/compose/bom)
- [Compose 1.10.6](https://developer.android.com/jetpack/androidx/releases/compose-ui#1.10.6), Google's [ComposeStarter catalog](https://github.com/android/wear-os-samples/blob/main/ComposeStarter/gradle/libs.versions.toml) and [API 36 configuration](https://github.com/android/wear-os-samples/blob/main/ComposeStarter/app/build.gradle.kts)
- [Activity releases](https://developer.android.com/jetpack/androidx/releases/activity)
- [WorkManager releases](https://developer.android.com/jetpack/androidx/releases/work)
- [Room setup and releases](https://developer.android.com/jetpack/androidx/releases/room), [Lifecycle 2.9.4](https://developer.android.com/jetpack/androidx/releases/lifecycle#2.9.4)
- [Coroutines 1.10.2](https://github.com/Kotlin/kotlinx.coroutines/releases/tag/1.10.2), [Media3 1.8.0](https://developer.android.com/jetpack/androidx/releases/media3#1.8.0) and [software license](https://github.com/androidx/media/blob/1.8.0/LICENSE)
- [Robolectric 4.16.1](https://github.com/robolectric/robolectric/releases/tag/robolectric-4.16.1), [4.16 SDK/JDK requirements](https://github.com/robolectric/robolectric/releases/tag/robolectric-4.16), [AndroidX Test core 1.7.0](https://developer.android.com/jetpack/androidx/releases/test#core-1.7.0)
- [Play target API policy](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)

## Verification design

The functional store draft keeps all Room-annotated entity/DAO/database declarations in Java and plans javac `annotationProcessor(libs.room.compiler)`. Official Room guidance recommends KSP for a module containing Kotlin. Java-only annotated types in a mixed module are a deliberate narrower choice, requiring successful compilation and generated-database tests; Kotlin must not refer directly to generated `_Impl` classes. If Kotlin Room declarations are introduced, configure a compatible KSP processor instead of expecting javac to read Kotlin annotations.

Root `verifyBaseline` and `baselineGateTests` are prerequisites for supported debug tests/build/lint. Per-variant startup verification uses AGP's MERGED_MANIFEST artifact, requiring exactly one non-exported AndroidX Startup provider with one WorkManager initializer. `testDebugUnitTest` also depends on the pure model module tests.

`preReleaseBuild` and direct release package/bundle tasks depend on `verifyProductionContent`. This is a fail-closed promotion gate with four missing-source records. It does not replace canonical Quran data integrity tests or expert review. It can be deliberately disabled by modifying source/build or excluding Gradle tasks; supported CI must forbid bypassing its checks.

Release minification and resource shrinking are configured; actual R8/release compilation has not run. No signing key is committed. Cloud backup and automatic device-transfer payloads are excluded while future parent-authorized backup/restore is designed.

Keep `checkDebugAarMetadata`, lint warnings-as-errors and startup/content gates enabled. Do not suppress unsupported compile SDK checks, omit metadata validation, force unknown transitive downgrades, or disable obfuscation to hide failures. Inspect the resolved dependency graph because version aliases alone do not pin every transitive artifact.

## Blocked execution

Initial Python download returned `Operation not permitted`; local curl still exits 7 because the configured proxy is unreachable. Official documentation/source examples were read through the web connector. Selected Maven POM/AAR bodies were not downloaded locally or unpacked, and the repaired Android build has not yet passed. CI is the next verification environment; record actual exits/results against its exact run SHA before claiming success.
