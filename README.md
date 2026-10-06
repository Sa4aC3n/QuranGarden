# Quran Garden | حديقة القرآن

Native Android project, Phase 0 engineering scaffold. The provided product contracts are preserved in REQUIREMENTS.md, SPEC-KIT.md and MASTER-PROMPT.md.

## Current delivery

- Native Kotlin/Compose informational preview with Arabic default, English switch and RTL/LTR layouts.
- `:core:model` immutable identities, metadata and explicitly scoped repository ports.
- Source safety/localization checks, WorkManager Startup checks and fail-closed content provenance gate.
- No Quran/audio/religious payloads, child records, persistence adapter, PIN, learning engine or cloud integration yet.

**Build status: unverified.** Android SDK/Gradle downloads could not run in this session because shell network access was unavailable. The source is a reviewable starting point, not an APK or completed application. See docs/PHASE-0-REPORT.md.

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
