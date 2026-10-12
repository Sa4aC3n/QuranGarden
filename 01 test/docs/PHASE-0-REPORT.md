# Phase 0 completion report

Historical report: this records the Phase 0 working-tree state before the subsequent GitHub source publication request. See [GITHUB-SNAPSHOT.md](GITHUB-SNAPSHOT.md) for that separate delivery; source publication does not complete the blocked Android build gate.

Current engineering evidence supersedes that initial blockage: native compile,75 tests, actual packaged-source integrity, merged-manifest startup, debug assembly and lint now pass, and the API35 functional device flow passed. The verified wrapper and fresh Room schema1 are included. See [FUNCTIONAL-PREVIEW-REPORT.md](FUNCTIONAL-PREVIEW-REPORT.md) for the exact latest source/run, artifact hashes and remaining product/release scope. This does not mark every later phase complete.

PHASE: 0 — native project and engineering baseline

Starting SHA: `44fa65cdbf58e5e8954c00868bc63bf7d73a3419`

Ending SHA: not committed. The Android build/test gate is blocked; the implementation remains a reviewable working-tree snapshot in the delivery archive. The archive includes a bundle of the baseline documentation commit only.

Status: **PARTIAL — Android compilation and runtime verification blocked**.

## Implemented

- Independent native Android Gradle project with `:app` and pure JVM `:core:model` modules.
- Kotlin/Compose bilingual informational preview; Arabic default, explicit Arabic/English resources, switchable RTL/LTR. Large controls, scrollable bounded-width layout, no animation. No Quran text or child-owned data in this screen.
- Immutable child/ayah/profile/progress/content metadata and explicit scoped repository ports. No database adapter, seeded samples or destructive initialization.
- Pinned dependency catalog, SDK target 36, JVM target 17, debug application suffix, release shrinking configuration (unverified by compilation).
- Default WorkManager AndroidX Startup strategy; source check plus prepared merged-manifest verification via AGP artifact API. No custom Application/provider/initializer path.
- Python source/secrets/localization/provenance gates and 27 adversarial tests. Production provenance intentionally fails for four missing datasets.
- 16 Kotlin/JUnit model test methods, **not executed**.
- Prepared CI, build instructions, architecture and safety documentation. No remote repository or CI run created.

Reused existing: exact supplied contracts and audit/plan. Fixed: no preexisting app defects; additional gate tests guard path traversal, source overlay/symlink omissions, hidden credentials and conflicting WorkManager initialization.

Files changed: root configuration/README/ignore/CI; app build, manifest, backup exclusions, vector icon, resources and Compose source; core/model build/contracts/tests; content ledger; tools and tests; docs. No source attachment originals or Drive sharing settings changed.

Migrations: none; no database implemented. Stored child isolation, PIN, learning state, sync and Quran payload integrity tests remain later-phase work. Composite key tests do not prove database isolation.

## Commands and actual results

| Command / check | Result |
| --- | --- |
| `git init -b main`, baseline docs commit, `git rev-parse HEAD` | PASS — baseline SHA recorded above |
| `python3 -m unittest discover -s tools/tests -v` | PASS — 27 tests |
| `python3 tools/verify_baseline.py --root .` | PASS — source safety/localization only |
| `python3 tools/verify_content.py --root .` | Expected exit 1 — four MISSING categories, production BLOCKED |
| `git diff --check` | PASS for tracked changes; untracked source also reviewed separately |
| Gradle/SDK download attempt | Initial sandbox `Operation not permitted`; added-network requests canceled before completion |
| Default curl checksum download | Exit 7 — cannot connect to configured proxy port 8080 |
| `./gradlew clean`, `testDebugUnitTest`, `assembleDebug`, `lintDebug` | NOT RUN — official wrapper, Gradle and Android SDK unavailable |
| Merged-manifest WorkManager check | NOT RUN on real app — manifest merge requires toolchain; fixtures pass |
| Release/R8, emulator/device, RTL rendering, font scaling, process recreation | NOT RUN |

Build result: **UNVERIFIED**. No APK, no signed release, no claim of Play readiness. The selected versions are based on official compatibility documentation; artifact resolution and actual compilation may expose further changes required.

## Acceptance criteria

- [x] Preserve supplied specifications and baseline audit.
- [x] Native source scaffold; no WebView.
- [x] Conceptual local-first/child-scoped/content boundaries documented.
- [x] No generated Quran/religious payload or child records.
- [x] Source/localization safety gate and adversarial gate tests pass.
- [x] Production promotion refuses missing provenance.
- [ ] Official checksum-pinned Gradle wrapper generated.
- [ ] Android/JVM tests execute and pass.
- [ ] Debug assemble and lint execute and pass.
- [ ] Actual merged manifest and WorkManager startup verified.
- [ ] Runtime Arabic/English and device acceptance checks.
- [ ] Implementation commit after build gate passes.

## Git diff summary and next safe step

All new source belongs to authorized Phase 0. Baseline docs are committed; implementation remains uncommitted because the build gate has not passed. Source ZIP preserves that work without including secrets, SDKs or caches.

Finish Phase 0 by enabling the environment's requested network permission, installing Gradle 9.3.1/Android SDK 36, generating the official wrapper, resolving/building/testing/linting, then correcting any failures and committing only after gates pass. Do not advance Phase 1 while the engineering baseline is unverified. Approved content sources are additionally required for the later content phase and production release.
