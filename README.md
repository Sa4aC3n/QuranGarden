# Quran Garden | حديقة القرآن

Native Kotlin/Compose Android project, functional preview in development. The provided product contracts are preserved in REQUIREMENTS.md, SPEC-KIT.md and MASTER-PROMPT.md.

## Current delivery

Functional native Android debug preview, with the verified delivery below. The complete production application is still in development.

- Original Tanzil Uthmani v1.1 Quran assets: all 114 surahs and 6,236 ayahs, immutable text and canonical/checksum validation.
- Arabic/English Compose onboarding, parent gate, child profiles, Quran browsing, garden/reviews/achievements and session resume.
- Child-scoped Room v1 storage, encrypted AndroidKeyStore-backed parent PIN metadata, persisted throttling and background lock.
- Hidden recall and linking require explicit parent confirmation before durable credit; assisted recall cannot pass; completion/failure events commit atomically.
- Media3 player uses source-confirmed per-ayah intervals only. Official Mishary/Hafs links and canonical intervals are included; playback requires Internet and never uses fabricated timings. Offline recordings are not bundled.

**Verification: native debug build,75 tests, lint and the API 35 functional device flow passed.** Official source acquisition and 28 safety-gate fixtures also passed. [Download the debug APK artifact](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37627372145/artifacts/11485620292) and see [the Arabic phase report](docs/STATUS-AR.md) or [detailed evidence](docs/FUNCTIONAL-PREVIEW-REPORT.md). Production remains blocked for required unreviewed/missing content.

## Open from another device

The source repository is [Sa4aC3n/QuranGarden](https://github.com/Sa4aC3n/QuranGarden). It is private, so sign in with an authorized GitHub account to download or clone it:

```bash
git clone https://github.com/Sa4aC3n/QuranGarden.git
cd QuranGarden
```

You can also use GitHub's **Code → Download ZIP**. On a phone, extract it inside `ai` to keep a local project folder. Open the project root in Android Studio on a development machine. GitHub stores source code; cross-device child progress sync is not implemented in this phase. Generated caches, SDKs, local paths, signing keys and credentials must not be uploaded.

## Build prerequisites

Python 3.10+, JDK 17 or 21, Android SDK platform 36 and build-tools 36.0.0, Gradle 9.3.1. Android SDK licenses must be accepted by the developer using the tools. Dependency versions are pinned in gradle/libs.versions.toml and explained in docs/BUILD-BASELINE.md.

Create ignored local.properties with `sdk.dir` pointing to your installed SDK, or set ANDROID_HOME. The official checksum-pinned Gradle 9.3.1 wrapper is included and was generated/verified by CI. Build with:

```bash
./gradlew clean testDebugUnitTest assembleDebug lintDebug
```

Standalone checks that require no Android downloads:

```bash
python3 -m unittest discover -s tools/tests -v
python3 tools/verify_baseline.py --root .
python3 tools/verify_content.py --root .
```

The last command intentionally returns nonzero until all required production sources, distribution rights, reviewer evidence and checksummed payloads are verified. No production release is permitted at this baseline. Release task prerequisites invoke this check; supported CI must retain these gates and never use Gradle `-x` to exclude them.

The CI workflow runs on pushes, pull requests and manual dispatch. It installs the pinned Gradle version, attempts baseline tests/build/lint and uploads debug artifacts only after success. Check the repository's Actions tab for actual results; source publication does not establish a successful Android build. See docs/GITHUB-SNAPSHOT.md for the source publication scope.
