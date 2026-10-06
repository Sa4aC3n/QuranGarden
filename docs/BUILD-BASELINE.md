# Build baseline decisions

Date checked: 2026-10-06. Versions below were selected using official documentation; artifact download/compilation remains unverified in this session.

| Component | Selected | Reason |
| --- | --- | --- |
| Android Gradle Plugin | 9.1.1 | Stable compatibility documentation declares Gradle 9.3.1, Build Tools 36.0.0, JDK minimum 17 and built-in Kotlin 2.2.10. A newer 9.4 exists; this baseline chooses the documented compatible stable 9.1.1 pair. |
| Gradle | 9.3.1 | Matching AGP requirement. Wrapper generation pending network/toolchain access. |
| Kotlin and Compose compiler plugin | 2.2.10 | Matches AGP built-in Kotlin; no separate kotlin-android plugin. Pure JVM module uses kotlin-jvm. |
| Compose BOM | 2026.09.00 | Official stable BOM documentation; compiler version is independent and follows Kotlin. |
| Activity Compose | 1.13.0 | Official September 2026 stable release. |
| WorkManager | 2.12.0 | Official September 2026 stable release. Plain Application, default AndroidX Startup initializer only; no custom initialization or worker yet. |
| Coroutines | 1.10.2 | Explicit version for Flow repository contracts; not claiming latest. Resolve/build compatibility still pending. |
| JVM bytecode | 17 | Aligned Java/Kotlin target. Environment has JDK 21; CI uses JDK 17. |
| compileSdk / targetSdk | 36 / 36 | Meets documented new-app submission target as of 2026-10-06; recheck at actual store release. |
| minSdk | 26 | Initial coverage decision (Android 8+) simplifying Java time support; no claim all device acceptance checks passed. |
| applicationId | com.qurangarden.app | Selected baseline identifier; debug suffix .debug. No external account/service/signing configured. Ownership/availability must be checked before store integrations, then kept stable. |

Official references:

- [AGP 9.1.1 compatibility](https://developer.android.com/build/releases/agp-9-1-0-release-notes)
- [Built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin)
- [Compose BOM](https://developer.android.com/develop/ui/compose/bom)
- [Activity releases](https://developer.android.com/jetpack/androidx/releases/activity)
- [WorkManager releases](https://developer.android.com/jetpack/androidx/releases/work)
- [Play target API policy](https://support.google.com/googleplay/android-developer/answer/11926878?hl=en)

## Verification design

Root `verifyBaseline` and `baselineGateTests` are prerequisites for supported debug tests/build/lint. Per-variant startup verification uses AGP's MERGED_MANIFEST artifact, requiring exactly one non-exported AndroidX Startup provider with one WorkManager initializer. `testDebugUnitTest` also depends on the pure model module tests.

`preReleaseBuild` and direct release package/bundle tasks depend on `verifyProductionContent`. This is a fail-closed promotion gate with four missing-source records. It does not replace canonical Quran data integrity tests or expert review. It can be deliberately disabled by modifying source/build or excluding Gradle tasks; supported CI must forbid bypassing its checks.

Release minification and resource shrinking are configured; actual R8/release compilation has not run. No signing key is committed. Cloud backup and automatic device-transfer payloads are excluded while future parent-authorized backup/restore is designed.

## Blocked execution

Initial Python download returned `Operation not permitted`. Default curl returned `curl: (7) Failed to connect to proxy port 8080`. Requested additional network permissions did not complete; download requests were canceled while waiting. No SDK archive, Gradle archive or wrapper JAR was downloaded. Do not infer a successful build from documentation or source checks.
