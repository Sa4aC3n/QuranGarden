# Quran Garden | حديقة القرآن

Native Kotlin/Compose Android project, functional preview in development. The provided product contracts are preserved in REQUIREMENTS.md, SPEC-KIT.md and MASTER-PROMPT.md.

## Current delivery

Functional preview source under integration, not a completed production application.

- Original Tanzil Uthmani v1.1 Quran assets: all 114 surahs and 6,236 ayahs, immutable text and canonical/checksum validation.
- Arabic/English Compose onboarding, parent gate, child profiles, Quran browsing, garden/reviews/achievements and session resume.
- Child-scoped Room v1 storage, encrypted AndroidKeyStore-backed parent PIN metadata, persisted throttling and background lock.
- Hidden recall and linking require explicit parent confirmation before durable credit; assisted recall cannot pass; completion/failure events commit atomically.
- Media3 player uses source-confirmed per-ayah intervals only. Official Mishary/Hafs links and canonical intervals are included; playback requires Internet and never uses fabricated timings. Offline recordings are not bundled.

**Verification status: first functional compile and74 tests passed; lint repair and device checks pending.** Official source acquisition and28 safety-gate fixtures also passed. See docs/FUNCTIONAL-PREVIEW-REPORT.md for exact evidence and remaining scope. See docs/RESUMPTION-AUDIT-2026-10-07.md and the latest Actions run for current evidence. Production remains blocked for required unreviewed/missing content.

## Open from another device

The source repository is [Sa4aC3n/QuranGarden](https://github.com/Sa4aC3n/QuranGarden). It is private, so sign in with an authorized GitHub account to download or clone it:

```bash
git clone https://github.com/Sa4aC3n/QuranGarden.git
cd QuranGarden
```

You can also use GitHub's **Code → Download ZIP**. On a phone, extract it inside `ai` to keep a local project folder. Open the project root in Android Studio on a development machine. GitHub stores source code; cross-device child progress sync is not implemented in this phase. Generated caches, SDKs, local paths, signing keys and credentials must not be uploaded.

## Build prerequisites

Python 3.10+, JDK 17 or 21, Android SDK platform 36 and build-tools 36.0.0, Gradle 9.3.1. Android SDK licenses must be accepted by the developer using the tools. Dependency versions are pinned in gradle/libs.versions.toml and explained in docs/BUILD-BASELINE.md.

Create ignored local.properties with `sdk.dir` pointing to your installed SDK, or set ANDROID_HOME. Use installed Gradle 9.3.1 to generate the official wrapper:

```bash
gradle wrapper --gradle-version 9.3.1 --distribution-type bin
./gradlew clean testDebugUnitTest assembleDebug lintDebug
```

The official wrapper has not been generated in this session. After successful generation, preserve gradlew, gradlew.bat, gradle/wrapper/gradle-wrapper.jar and checksum-pinned gradle-wrapper.properties in the next source snapshot. Do not substitute an unverified handwritten wrapper.

Standalone checks that require no Android downloads:

```bash
python3 -m unittest discover -s tools/tests -v
python3 tools/verify_baseline.py --root .
python3 tools/verify_content.py --root .
```

The last command intentionally returns nonzero until all required production sources, distribution rights, reviewer evidence and checksummed payloads are verified. No production release is permitted at this baseline. Release task prerequisites invoke this check; supported CI must retain these gates and never use Gradle `-x` to exclude them.

The CI workflow runs on pushes, pull requests and manual dispatch. It installs the pinned Gradle version, attempts baseline tests/build/lint and uploads debug artifacts only after success. Check the repository's Actions tab for actual results; source publication does not establish a successful Android build. See docs/GITHUB-SNAPSHOT.md for the source publication scope.
