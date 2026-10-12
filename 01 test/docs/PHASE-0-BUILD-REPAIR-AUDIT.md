# Phase 0 build repair — pre-implementation audit

Date: 2026-10-07. User reports emulator shows only informational preview and expects implemented application behavior.

Starting remote SHA: `41037464b321aa401cf9911d7660dd2870b4a830`. Local SHA: `44fa65cdbf58e5e8954c00868bc63bf7d73a3419`; working tree is the previously uploaded 46-file snapshot plus CI setup fix, uncommitted locally. Remote main unchanged since prior upload; no newer user code found.

Existing architecture: :app Compose preview; :core:model immutable contracts; Python source/content gates. Existing tests: 27 passing Python fixtures; 16 Kotlin tests pending. Database/startup: plain Application/default WorkManager initializer, no child storage or startup reset.

Known defects: GitHub run 37542833573 failed :app:checkDebugAarMetadata; pinned Compose libraries require compileSdk >=37 while application/CI use36. UI is intentionally an informational shell; actual learning/profile/auth features do not exist.

Repair scope first: compileSdk37 (targetSdk36 retained as separate decision), CI platform37, real debug build/test/lint via CI, official wrapper generation/export if compilation succeeds. Preserve safety/content gates and native app ID. No source content or child data changed.

Files expected: app/build.gradle.kts, CI workflow, build docs/reports. Do not touch supplied contracts or unrelated files. Migration: none. Privacy: no new permissions/data. Content: no generated/imported religious payload.

Acceptance: actual debug assemble/tests/lint and merged startup checks pass, exact evidence recorded; no fabricated completion. Follow-up functional phases each require recorded audit and tests. Verified content acquisition remains separate and blocks production until rights/review/integrity are documented.
