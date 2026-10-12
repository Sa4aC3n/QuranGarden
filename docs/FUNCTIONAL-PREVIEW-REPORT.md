# Functional preview delivery report

Date: 2026-10-07. Status: **PASS for the functional debug checkpoint; PARTIAL for the complete product.**

Starting remote checkpoint: `58463df43c1e6ff442092ee7d60291dd1730fcf2`. Tested ending source: `7d2d7701e288677cd22663e4b0b32edb9f15d2e6`. Later documentation-only commits do not change this tested app/test source.

The informational Phase 0 screen is replaced by a native Kotlin/Compose Android application with offline Quran browsing, parent/child setup, resumable learning and persisted progress. This is version 0.1.0-functional-preview-debug, not the complete 77-state product or a signed store release. The original REQUIREMENTS.md, SPEC-KIT.md and MASTER-PROMPT.md remain unchanged. The Arabic phase-by-phase status is in [STATUS-AR.md](STATUS-AR.md).

## Implemented behavior

- Arabic default and explicit English/RTL/LTR switching; garden, library, review, growth and bag tabs; real library/lesson buttons. Header respects status-bar/display-cutout insets, including the initial session screen.
- Six-digit parent PIN: salted PBKDF2-SHA256 hash, encrypted AndroidKeyStore-backed vault, durable failed attempts/lockout, five-minute foreground authorization and revocation on background. No plaintext PIN or recovery bypass is persisted.
- Local UUID child profiles and daily plans 1–10, parent-gated changes/deletion, child-scoped Room progress/attempts/session/unlocks and non-secret DataStore selected-child/language preferences. Quran content is immutable outside the mutable database.
- Single-ayah WHY→LISTEN→SEE→REPEAT→PRACTICE→RECALL→CONNECT→VERIFY→COMPLETE flow. UNDERSTAND is skipped until reviewed meanings exist. Assisted recall remains blocked across Activity recreation until an explicit new attempt. General coaching is not a sourced religious purpose card.
- Adjacent source ayah linking, explicit parent-observation confirmation plus fresh PIN, atomic/idempotent completion/failure/progress and saved-session resumption. Starting another ayah preserves an unfinished session. Listening alone cannot grant mastery.
- Deterministic review algorithm v1 with 0/1/3/7/14/30-day intervals, due-time credit boundaries and durable milestones. This is a foundation, not the full adaptive review/reward/report system.
- Media3 source-mapped Mishary/Hafs per-ayah streaming on explicit play, with availability/buffering/pause/error states and stop-on-background/hidden stages. No recording bytes or offline downloads are bundled.

## Executed evidence

[Final workflow run](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37627372145) uses JDK 17, checked-in checksum-pinned Gradle 9.3.1 wrapper, AGP 9.1.1 and compile/target SDK 36. The device is API 35 google_apis/x86_64 with KVM.

| Check | Actual result |
| --- | --- |
| Python safety-gate fixtures | 28 passed |
| Source/localization and merged-manifest startup gates |PASS; one default WorkManager initializer |
| Native Kotlin/Java compilation and generated Room adapters |PASS |
| `./gradlew clean testDebugUnitTest assembleDebug lintDebug` |PASS; 75 tests in 15 suites, zero failures/errors |
| Actual packaged Quran/audio integrity |PASS;114 chapters/6236 ayahs and original timing intervals |
| Lint |Zero errors/warnings; 14 retained informational target/dependency upgrade hints |
| `./gradlew connectedDebugAndroidTest` |PASS; 1 cohesive real-device integration test, zero failures/errors |
| Official wrapper generation/checksums and execution |PASS; Unix executable mode and distribution checksum pinned |
| Production-content check |Expected rejection; no release promotion |

Device assertions cover original Quran load, real AndroidKeyStore enrollment, assisted-recall protection across recreation, unaided recall/linking, rejection of missing parent observation, parent-confirmed durable completion, wrong-PIN/direct-handler plan denial, two-child isolation, restored unfinished session and background lock. Actual Compose library/lesson actions and rendered Arabic/English screen text are checked. Screenshot capture waits for Compose layout/draw and AGP collects additional output before uninstalling the debug test installation. Manual review confirms the expected Arabic listening/Quran/garden and English garden screens; it is not a full accessibility audit. AndroidTest-only reset helpers enforce the isolated .debug package and never run in production startup.

## Artifacts

- [Debug APK artifact](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37627372145/artifacts/11485620292): `17,035,327` bytes; APK SHA256 `9f31140c3d1d21c20bede578feeb8d05d5d6ac8700ff4e4ee023a2a5dfe54791`.
- [Device XML, diagnostics and four real screenshots](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37627372145/artifacts/11484967532). Verification reports and wrapper are also archived in the same run. Connected GitHub authentication is required for this private repository.
- [Machine-readable build receipt](DEBUG-BUILD-RECEIPT.json) records source/run identity, artifact ZIP digests and screenshot hashes. Downloaded ZIP digests and every source-acquisition manifest hash were checked before extraction/import.
- Portable source archive preserves project-root folder QuranGarden and wrapper modes; excludes Git metadata, build caches, local SDK paths, signing keys and credentials. On a phone, extract it inside ai to obtain ai/QuranGarden. Source access from another device does not sync child progress.

## Source integrity, privacy and migrations

Tanzil Uthmaniv1.1 publisher bytes are unchanged, including its copyright notice, with CC BY3.0 attribution/link and verbatim-text restriction retained. Canonical keys/counts/order/strict UTF-8/checksums are validated. Official [acquisition37616804150](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37616804150) selected MP3Quran Mishary/Hafs timed read 123 after rejecting incompatible read 1 intervals and read 118 Fatihah numbering without repairing source values. All 114 publisher timing JSON files and usage-policy evidence are preserved; recordings stream from original publisher links.

Room uses fresh schema 1, exported in source control, with no seed/reset/destructive fallback. Repository tests include actual generated adapters, file-backed reopen, atomic rollback, ownership and event deduplication. Future schema upgrades require explicit tested migrations; schema 1 is not migration evidence. Android backup is disabled. No accounts, cloud child-data transmission, microphone, location or analytics are implemented.

Production provenance retains Quran/audio as PENDING_REVIEW and meanings/purpose cards as MISSING. Mechanical integrity and publisher usage permission do not invent a human review identity. Release/R8/signing/Play readiness remains unverified and gated.

## Remaining scope and next safe work

Not completed: all77 product states; reviewed meanings/vocabulary/purpose collections; full memorization ranges/modes and expanded audio controls/reciters; complete adaptive review/rewards/garden evolution/parent reporting; morning/evening/bedtime journeys; offline recording download/cache/resume management; optional sync/backup/private challenges; physical-device/API26/API36, large-font, screen-reader, actual streamed playback/focus/error-recovery and full process-death restoration matrices; future migrations and signed release audits.

Next safe implementation: finish Phase 4 audio/session requirements and passage evidence, retain existing integrity/parent/isolation gates, then expand Phase 5–6 acceptance. Later sourced content still requires licensing and human review. No phase is marked complete solely because source files or a screenshot exist.

## Fixed verification defects

Earlier API 35 boot failed for runner disk capacity; disposable unused packages were removed and userdata bounded to 2 GiB. A later automation failure tried to find an uncomposed LazyColumn item; the test now scrolls the real list before clicking, preserving all assertions. Initial screenshot capture did not advance the Compose test clock; displayed-screen assertions and layout/draw waits now prevent stale images. Screenshot review identified the initial custom header's status-bar overlap, which this tested source fixes using safe-drawing insets. Prior failed/passed runs remain visible in Actions history; none is presented as final passing evidence.
