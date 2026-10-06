# Phase 0 — pre-implementation audit

Date: 2026-10-06 UTC. User authorized Phase 0 execution and then continuation after a phone power interruption.

Starting Git SHA: `44fa65cdbf58e5e8954c00868bc63bf7d73a3419` (new independent repository preserving supplied contracts and initial audit).

Git status at phase start: clean after the baseline documentation commit. Later `tools/`, `content/` and provenance modifications are authorized parallel implementation work for this phase, not unrelated user edits.

Current architecture / relevant features / tests: no Android source before this phase. Previous audit and implementation plan exist and are reused. Java 21 is installed; Android SDK and Gradle wrapper are absent.

Known defects: no app to compile or install. Requirement gaps: Android/build baseline, interfaces, source gates and CI. No database or migrations exist. No cloud/Firebase configuration, signing material or religious datasets supplied.

Files expected to change: root Gradle configuration/wrapper/ignore; app manifest, native Compose baseline screen and localized resources; core:model contracts and tests; Python checks/tests; content ledger; CI; phase documentation and architecture/build instructions.

Files that must not be touched: original attachments, managed workspace metadata, unrelated files, Google Drive sharing settings.

Migration impact: none, fresh scaffold only. Security/privacy impact: no child records collected; no account, network, microphone, camera or analytics feature. Quran content impact: no Quran text/audio/meanings/cards bundled; production release blocked by provenance gate.

Implementation plan: preserve contracts, initialize native scaffold; provision verified compatible toolchain; define small model/repository boundaries without later feature implementation; select exactly one WorkManager Startup initializer; add source/manifest/localization/provenance gates; build/test/lint; review and commit if available gates pass; upload reviewed archive, report and debug APK only if successfully built.

Acceptance tests: JVM model validation and scoped composite keys; adversarial safety/content gate tests; AR/EN resource parity; merged manifest WorkManager verification; `clean`, `testDebugUnitTest`, `assembleDebug`, `lintDebug`; release gate refuses missing provenance. Runtime/emulator checks are reported separately and never inferred from compilation.
