# Functional preview integration report

Date: 2026-10-07. Status: Android native build,75 tests and lint passed at e302abf3683e81e78a80407ba8a8a91121620a71; real device verification pending.

The informational Phase0 screen is replaced by native onboarding, encrypted PIN setup, child profiles, an actual Quran library and garden/learn/review/achievements/bag tabs. Immutable official Tanzil text is packaged offline; profiles/plans/progress/session checkpoints use scoped Room storage; selected child/language use non-secret DataStore preferences. Parent authorization expires after5min and revokes on background; failed PIN attempts persist before access grants. Reopening/restoring data never seeds or resets a database.

Sessions guide listening, source reading/repetition/practice, hidden recall, adjacent-ayah linking and explicit parent observation+freshPIN. Assisted recall stays blocked across recreation until a fresh retry. Completion and failure events commit atomically with progress/checkpoints; replay cannot duplicate credit/rewards. Earliest review timing and no passive-listening mastery are deterministic. One active session per child is retained; selecting another ayah resumes an unfinished session instead of silently overwriting it. Source-confirmed meanings and purpose cards remain unavailable; general learning prompts do not impersonate religious source material.

## Evidence

[First functional Android run37616804186](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37616804186) compiled native Kotlin/Java and generated Room implementations, passed AAR metadata/startup and assembled debug. Its XML reports contain74 tests in15 suites, zero failures/errors, covering pure domains, encrypted vault, actual Room persistence/transactions/ownership, source fixtures and the actual packaged Quran. Device job was correctly skipped afterlint failed; this is not device verification.

Lint produced23 findings: dynamic language splitting and reactive configuration read; Arabic typo; five English quantity/plural candidates; two KTX style suggestions;13 target/dependency-upgrade advisories. Fixes disable bundle language splitting for offline switching, use LocalConfiguration, correct the Arabic phrase and introduce AR/EN quantity resources. PIN writes deliberately retain checked synchronous Boolean commit results; UseKtx is suppressed only on those two methods. Upgrade advisories remain visible at informational severity because the explicit API36 preview matrix is tested and installing SDK37 failed in the available CI inventory. Correctness/security/AAR compatibility checks, warningsAsErrors and release content gates remain enabled. Production target/dependency readiness must be rechecked before release.

[Official source acquisition37616804150](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37616804150) validated MP3Quran Mishary/Hafs timed read123:114 chapters/6236 source intervals, with no key or boundary repair. Runtime payload hashes were checked before import. Player uses per-ayah streaming only upon an explicit user action, and stops when backgrounded or leaving listening/source-reading stages. Recording bytes/offline downloads/full playback review are not completed. Package tests now also check every runtime clip against the exact publisher JSON.

Prepared API35 device flow tests cover realAndroidKeyStore/PIN, actual source loading, assisted recall restoration, unaided linked recall, explicit parent observation rejection/acceptance, durable Room credit, wrongPIN/direct handler authorization rejection, two-child isolation, saved-session switching and background lock. It also exercises real Compose library/lesson buttons and saves AR/EN garden screenshots. These tests must actually pass before this report states device verification.

## Remaining product scope

This checkpoint is a functional debug preview, not the complete77-state product or a store release. Later work includes reviewed religious purpose/meaning collections, full journeys and modes, expanded audio controls/reciters/offline download management, richer review/rewards/parent reports, optional sync/backup/challenges and final accessibility/performance/privacy/migration/release audits. Production content remains blocked with Quran/audio source metadata PENDING_REVIEW and meanings/cards MISSING; no review identity is invented.

## Successful functional build and official wrapper

[Run37618429990](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37618429990), SHAe302abf3683e81e78a80407ba8a8a91121620a71, passed native compile,75 tests in15 suites (zero errors/failures), actual packaged Quran/audio mapping integrity, startup/assembly and lint. Lint XML reports zero errors/warnings and13 informational upgrade hints; these are retained, not claimed resolved. Production content remains blocked as intended.

The debug APK is17,035,327 bytes, SHA2567e38ce9f50cd32c81722ac5a40eb3b6c10db70c613f594ea0df22603f8629598. Official generated9.3.1 wrapper files were downloaded from artifact11480814916, with ZIP/hash manifest checked and executable mode restored. Wrapper JAR SHA256b3a875ddc1f044746e1b1a55f645584505f4a10438c1afea9f15e92a7c42ec13 and pinned binary distribution SHA256b266d5ff6b90eada6dc3b20cb090e3731302e553a27c5d3e4df1f0d76beaff06 match official values. CI now builds using the checked-in ./gradlew; generated fresh Room schema1 is included. Device evidence remains pending until the job completes.

## Device infrastructure failure and repair

The first API35 device job112784204513 in run37618429990 failed before testing/launching the application. Emulator log: FATAL Not enough space to create userdata partition; available7109.69MB, required7372.80MB. This is neither a passing device test nor an application assertion failure. The disposable runner now frees unused .NET/NDK packages and reserves a bounded2GiB userdata partition, with a180sec boot timeout so an infrastructure failure does not burn10minutes. Kotlin/Java compilation needs no NDK. Re-run device evidence is required before completion.

## First actual device execution

The repaired API35 emulator booted and ran the application in run37621672624. Initial real source load, realAndroidKeyStore PIN setup, profile creation, assisted-recall recreation protection, parent observation requirement and durable parent-confirmed completion passed before an automation failure at FunctionalFlowTest line144. The test attempted performScrollTo() directly on an offscreen LazyColumn item that had not yet been composed. The test now scrolls the actual list by its target text, then activates the real button. Assertions were not removed or bypassed. Source-audio readiness and listening/Quran-screen screenshots are added to the same functional flow. Full device completion still requires the corrected run.
