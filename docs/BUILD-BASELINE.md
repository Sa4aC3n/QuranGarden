# Build baseline decisions

## Identity update — 12 October 2026

User-selected current source identity: release `com.ajilika.qurangarden`; debug `com.ajilika.qurangarden.debug`. Current display labels are **روضة القرآن: حفظ ومراجعة** / **Quran Garden: Memorize & Review**. Native namespace/classes and Room schema paths remain `com.qurangarden.app`, and the project/GitHub name stays `QuranGarden`. The original component table's `com.qurangarden.app` application-ID row is preserved below as historical baseline evidence.

Exact identity source `6bb5b179dec786a96c38cf5e3e7a9bb8901e3797`, tree `76d0cab7ccd0243793ba2517fa1df81ed66634cd`, passed [CI38219939392](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38219939392), completed `2026-10-12T08:01:16Z`, on `work/app-identity-2026-10-12` before main promotion. Genuine debug/release manifests confirm the new IDs/Startup authorities and unchanged namespace MainActivity/reminder-receiver classes. The [identity receipt](APP-IDENTITY-VERIFICATION-2026-10-12.json) records **424 JVM/48 suites, zero failures/errors/skips**, unchanged previous case names/multiplicities and zero new JVM cases; 88 distinct Python fixtures, debug/release and AndroidTest source compilation, both lint variants 0 errors/0 warnings/20 informational hints, R8 and real no-APK graph/output gates passed. Device/package jobs skipped; Room1/2/3 exports unchanged. Artifact `11733962338` has 9305464 bytes/128 safe unique entries and SHA-256 `a61a25355243e6b609df875fdc86ae3f6c6f87b040caab88987e1d946569c088`.

Local 15 Node account-client and 6 mocked-browser cases also passed; all browser traffic was local/synthetic, not hosted or authenticated-service proof. One synthetic config fixture was corrected without adding tests or changing production client/config; there was no failed native identity run. The [implementation report](APP-IDENTITY-IMPLEMENTATION-2026-10-12.md) separates this finding from CI evidence. No APK/AAB or device/package task ran. The unchanged source/lint/R8/no-packaging gates remain in place.

A new application ID is a distinct Android installation with separate private data, Keystore, PIN and device consent. It cannot update or automatically migrate the existing old-ID app. Existing families must export an encrypted backup from the old app before uninstalling it, set up a new parent PIN, and explicitly restore the backup before creating additional profiles. Device permissions and reminder consent remain local. Installed transfer acceptance is open; historical receipts prove only their original source/identity.

Store package availability is unverified. **Quran Garden: Memorize & Review** is the exact requested 31-character app display name. **Quran Garden Memorize & Review** is a possible future 30-character Play title, without the colon; it is not a submitted listing. [The identity pre-audit](APP-IDENTITY-PRE-AUDIT-2026-10-12.md) preserves the authorized scope. Budget remains USD0/month, and complete product/content/Auth/device/release acceptance remains partial.

## Historical baseline — 7 October 2026

Date checked: 2026-10-07. The original Compose matrix failed the actual CI metadata check against API 36; installing API 37 also failed in that CI environment. The functional matrix below is now verified by [run37627372145](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37627372145), source `7d2d7701e288677cd22663e4b0b32edb9f15d2e6`: native compilation, generated Room adapters,75 tests, actual asset integrity, merged-manifest startup, debug assembly and lint passed. Lint has zero errors/warnings and14 informational upgrade hints. See `FUNCTIONAL-PREVIEW-REPORT.md` for device evidence and product limits; earlier audit documents retain historical failures.

| Component | Selected | Reason |
| --- | --- | --- |
| Android Gradle Plugin | 9.1.1 | Retained official pair: Gradle 9.3.1, Build Tools 36.0.0, JDK minimum 17 and built-in Kotlin 2.2.10; supports API 36. |
| Gradle | 9.3.1 | Matching AGP requirement. Official checksum-verified wrapper is checked in, including executable Unix launcher; CI builds through ./gradlew. |
| Kotlin and Compose compiler plugin | 2.2.10 | Matches AGP built-in Kotlin; no separate kotlin-android plugin. Pure JVM module uses kotlin-jvm. |
| Compose BOM | 2026.03.01 | Stable March maintenance line (Compose 1.10.6). Google's ComposeStarter sample pairs this BOM and UI test 1.10.6 with compileSdk 36. Replaces the API 37-requiring 2026.09.00 graph; actual project compilation remains required. No claim that every later BOM is incompatible. |
| Activity Compose | 1.13.0 | Retained March 11, 2026 stable release; Google's same API 36 sample selects it. Corrects the original document's September date. |
| WorkManager | 2.11.2 | March 25, 2026 stable maintenance release selected in place of the uncertain newer 2.12.0 graph. Plain Application/default AndroidX Startup only. |
| Room runtime/ktx/compiler/testing | 2.8.5 | September 9, 2026 stable maintenance patch. Room 2.8 requires minSdk 23 and Kotlin language 2.0+; all coordinates share one version. Javac processing and exact AAR metadata remain actual build checks. |
| Lifecycle runtime/viewmodel Compose | 2.9.4 | September 17, 2025 stable release, including the Compose compiler application fix; Kotlin language minimum 2.0. Direct requests do not force higher transitive dependencies down. |
| Coroutines core/Android/test | 1.10.2 | Existing stable version retained consistently across JVM contracts, Android dispatcher and tests. |
| Preferences DataStore | 1.2.1 | March 11, 2026 stable patch, using the stable Preferences delegate APIs. Kotlin language minimum 2.0 fits this toolchain; exact Android AAR/SDK compatibility must pass this project's metadata/build gates. No 1.3 alpha encryption/builder APIs are selected. |
| Media3 ExoPlayer | 1.8.0 | July 30, 2025 stable software, Apache 2.0. This does not approve any external recitation recording rights. |
| JUnit / Robolectric / AndroidX Test core | 4.13.2 / 4.16.1 / 1.7.0 | Stable JVM/database test dependencies. Robolectric API 36 runtime tests require JDK 21; explicit SDK 35 database fixtures can run on JDK 17 and verify that narrower runtime. |
| AndroidX runner / ext JUnit / Espresso | 1.7.0 / 1.3.0 / 3.7.0 | Official stable AndroidX Test coordinates. Compose UI test JUnit and test manifest follow the same Compose BOM as production UI. Device CI runs API 35 with animations disabled, after baseline verification. |
| JVM bytecode | 17 | Matching Java/Kotlin targets. AGP runs on JDK 17+; actual Robolectric SDK 36 execution requires JDK 21. |
| compileSdk / targetSdk | 36 / 36 | Verified preview matrix. Current Play target requirements and newer compatible dependencies must be rechecked before any store release. |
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
- [DataStore 1.2.1 and stable Preferences dependency](https://developer.android.com/jetpack/androidx/releases/datastore#1.2.1)
- [Coroutines 1.10.2](https://github.com/Kotlin/kotlinx.coroutines/releases/tag/1.10.2), [Media3 1.8.0](https://developer.android.com/jetpack/androidx/releases/media3#1.8.0) and [software license](https://github.com/androidx/media/blob/1.8.0/LICENSE)
- [Robolectric 4.16.1](https://github.com/robolectric/robolectric/releases/tag/robolectric-4.16.1), [4.16 SDK/JDK requirements](https://github.com/robolectric/robolectric/releases/tag/robolectric-4.16), [AndroidX Test core 1.7.0](https://developer.android.com/jetpack/androidx/releases/test#core-1.7.0)
- [AndroidX Test stable runner/JUnit/Espresso versions](https://developer.android.com/jetpack/androidx/releases/test), [Gradle wrapper verification](https://docs.gradle.org/current/userguide/gradle_wrapper.html#sec:verification), [official distribution/JAR checksums](https://gradle.org/release-checksums/), [emulator runner behavior](https://github.com/ReactiveCircus/android-emulator-runner)
- [Play target API policy](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)

## Verification design

The functional store draft keeps all Room-annotated entity/DAO/database declarations in Java and plans javac `annotationProcessor(libs.room.compiler)`. Official Room guidance recommends KSP for a module containing Kotlin. Java-only annotated types in a mixed module are a deliberate narrower choice, requiring successful compilation and generated-database tests; Kotlin must not refer directly to generated `_Impl` classes. If Kotlin Room declarations are introduced, configure a compatible KSP processor instead of expecting javac to read Kotlin annotations.

Root `verifyBaseline` and `baselineGateTests` are prerequisites for supported debug tests/build/lint. Per-variant startup verification uses AGP's MERGED_MANIFEST artifact, requiring exactly one non-exported AndroidX Startup provider with one WorkManager initializer. `testDebugUnitTest` also depends on the pure model module tests.

`preReleaseBuild` and direct release package/bundle tasks depend on `verifyProductionContent`. This fail-closed promotion gate retains Quran/audio as PENDING_REVIEW and meanings/purpose cards as MISSING. Official source bytes, rights evidence and mechanical integrity do not substitute for expert review. Supported CI must forbid modifying or excluding these checks to bypass promotion requirements.

Release minification and resource shrinking are configured; actual R8/release compilation has not run. No signing key is committed. Cloud backup and automatic device-transfer payloads are excluded while future parent-authorized backup/restore is designed.

Keep `checkDebugAarMetadata`, lint warnings-as-errors and startup/content gates enabled. Do not suppress unsupported compile SDK checks, omit metadata validation, force unknown transitive downgrades, or disable obfuscation to hide failures. Inspect the resolved dependency graph because version aliases alone do not pin every transitive artifact.

CI generates the official Gradle 9.3.1 binary wrapper only after baseline tests/build/lint and the expected content rejection have passed. It compares the HTTPS distribution checksum with the recorded official binary SHA-256 and independently verifies the generated wrapper JAR. The `gradle-9.3.1-wrapper` artifact contains both launchers, wrapper JAR/properties and file checksums; exporting an artifact does not check those files into the repository. Test and lint reports are preserved even on failure. A dependent API 35 emulator job runs `connectedDebugAndroidTest`, saves its real exit status before collecting diagnostics, and always uploads device reports, logcat and available screenshots. Flow screenshots use AGP additional test output and are collected before test-app uninstall, after asserting the rendered screen and waiting for Compose drawing. Compilation and that emulator check do not replace physical-device, API 26/36, Arabic/RTL, playback and restoration acceptance.

## Blocked execution

Local Android execution remains unavailable because this workspace lacks the Gradle/SDK toolchain and its shell proxy cannot fetch it. Android checks execute through connected GitHub Actions, which now clears native build, tests and lint on the exact functional source above. APK/report artifacts are downloaded through the connector and checked against their published ZIP digests. Local standalone checks do not replace those Android results. Device and delivery evidence is recorded separately in `FUNCTIONAL-PREVIEW-REPORT.md`.
