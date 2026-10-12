# Ajilika app identity and Rawdat Al Quran branding — 12 October 2026

The owner selected **روضة القرآن: حفظ ومراجعة** / **Quran Garden: Memorize & Review**, with release application ID **`com.ajilika.qurangarden`**. **Status: PASS for this bounded source integration**, including completed exact-source native verification and genuine merged-manifest inspection. Wider product/device/release acceptance remains PARTIAL.

Starting main is `0f86ad3ebe4967c31d327a28e46b3bf21c06def0`, tree `53387eef2377867c8eff8b85d7d1f336863dc6be`. Source `6bb5b179dec786a96c38cf5e3e7a9bb8901e3797`, tree `76d0cab7ccd0243793ba2517fa1df81ed66634cd`, is verified on `work/app-identity-2026-10-12` before main promotion. The [pre-audit](APP-IDENTITY-PRE-AUDIT-2026-10-12.md) preceded source edits and records the later fixture finding separately.

## Resulting identity

| Field | Value |
| --- | --- |
| Arabic launcher and application-header title | روضة القرآن: حفظ ومراجعة |
| English launcher and application-header title | Quran Garden: Memorize & Review |
| Release installation ID | `com.ajilika.qurangarden` |
| Debug installation ID | `com.ajilika.qurangarden.debug` |
| Native code/resource namespace | `com.qurangarden.app`, unchanged |
| Technical project/repository | `QuranGarden` / `Sa4aC3n/QuranGarden`, unchanged |
| Publisher and public support | ajilika technologies / ajilika.tec@gmail.com, unchanged |

Both `app_name` (launcher) and `f_app_name` (functional header) match in all three resource directories. Default resources remain Arabic; English XML correctly escapes the ampersand. Arabic welcome/preview copy uses the new base brand `روضة القرآن`. The existing weighted native header supports wrapping; no header structure was changed. Actual native mobile/large-font acceptance remains separate.

The exact English display title contains31 characters. Future Play listing titles are limited to30: `Quran Garden Memorize & Review` is the documented30-character alternative without the colon. It is not a submitted or reserved store title. Package availability/ownership and a Play listing remain unverified; no store action was performed.

## Files and preserved boundaries

The checked source delta has13 paths:12 modified and one pre-audit added. All653 other baseline blobs/modes remain identical; no deletion or mode change occurred.

- `app/build.gradle.kts`: only applicationId changed; native namespace, versions, debug suffix and dependencies remain intact.
- Six localized resource files: launcher/header titles and old Arabic welcome/preview brand references. The three functional-string files also gained a missing final newline.
- `.github/workflows/android-baseline.yml`: optional device screenshot pull uses the new debug ID, and verification reports include the two actual merged manifests. Existing tasks, package/device guards and no-APK checks remain intact.
- Three local account-deletion/privacy page sources: literal brand substitutions only, including Settings→Apps instructions. Production client/configuration, form IDs, CSP, script behavior, policy statements and draft labels are unchanged; nothing was hosted.
- One existing browser fixture: explicitly mocks the public configuration in both configured and unconfigured scenarios. The six existing cases/assertions are preserved; no new case was invented.

Kotlin/Java classes/packages, all native test sources, Room1/2/3 entities/migrations/exports, Snapshotv1/v2 and QGE1 encryption, persistence keys/AAD, Quran/audio/meaning assets and checksums, original three contracts, Supabase schema/configuration and all religious approval boundaries are unchanged. Existing `.qge` backup filenames remain technical identifiers rather than display titles.

## Installation and existing data

Android treats the new applicationId as a separate app with its own private data, Keystore, PIN, cloud session, permissions and device reminder consent. It cannot update the installed old-ID app or automatically access its private storage. Auto-backup/device transfer remains disabled.

For an existing family, export an encrypted portable backup from the old app before uninstalling it. Configure the new installation's parent PIN and explicitly restore that backup before creating additional profiles. Portable snapshots retain the same child UUIDs/progress/settings/plans and remain package-independent; PIN material, cloud credentials and device keys are deliberately not transferred. No installation or data transfer was performed by this source batch.

## Verification and findings

Local checks completed:

- 88 existing Python safety-fixture cases, source safety and default no-packaging gate: PASS.
- Exact XML titles/ampersand/locale parity, English character counts, original contracts and unchanged core/schema/assets/data/client/config hashes: PASS.
- Existing Node client/security checks:15 passed, zero failures/skips; JavaScript syntax check passed.
- Existing local mocked browser checks:6 passed, including pending/configured pages, language switching/320px layout, confirmations, family mismatch, hidden-page clearing and uncertain deletion. All requests are fulfilled locally or synthetically; no real account/deletion/cloud endpoint was called.

The first browser launch was blocked by default command-sandbox local socket permissions. Supported additional-network command permission let the locally intercepted browser run. It then exposed a historical fixture assumption: `configured:false` loaded the real public config, now populated by an earlier activation batch. The test-only correction serves an empty synthetic configuration for that case. All six genuine existing scenarios then passed without altering production behavior or weakening assertions.

Native [CI38219939392](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38219939392) completed **successfully** at `2026-10-12T08:01:16Z` for exactly source/tree above. The completed log and genuine reports establish debug/release and AndroidTest source compilation, **424 JVM tests in48 suites with zero failures/errors/skips**,88 distinct Python cases, lint debug/release with zero errors/warnings and20 informational hints each, R8 mapping, and actual task/output no-APK gates. All424 previous named cases and multiplicities are preserved; this identity batch adds zero JVM cases. AndroidTest source compilation is not device execution. Device/package jobs were skipped.

Artifact `11733962338`, `quran-garden-verification-reports`, is9305464 bytes,128 safe unique entries, SHA256 `a61a25355243e6b609df875fdc86ae3f6c6f87b040caab88987e1d946569c088`. The root and independent reviewer inspect the same genuine ZIP; no APK/AAB entry exists. Room1/2/3 raw compiler exports remain byte-identical, with Room3 identity `5e35de9b05ea6329f3f3dea55db9cf38` and13 tables. Production content readiness remains BLOCKED. The [machine-readable receipt](APP-IDENTITY-VERIFICATION-2026-10-12.json) records exact source, jobs, hashes and scope.

Actual merged debug/release manifests prove the new installation IDs. Both retain launcher `com.qurangarden.app.MainActivity` and reminder receiver `com.qurangarden.app.reminders.HabitReminderTimeReceiver`. Startup authorities become `com.ajilika.qurangarden.debug.androidx-startup` / `com.ajilika.qurangarden.androidx-startup`, retain default WorkManager initialization, and keep backup/cleartext traffic disabled. Debug/release manifest SHA256 values are `28ed055f52963fb22387cd4060d74fd572e78d90d2df0f980aa7ff8848ca36e3` / `647e7cbc1e51ca2442059e1c5535b887f76feede6778b7b21ffb771cb34ea509`.

## Acceptance and publication

- [x] Requested localized display names and release/debug IDs implemented.
- [x] Local source/Node/mock-browser checks pass and historical data/security formats remain unchanged.
- [x] Completed exact-source native CI and genuine report/merged-manifest inspection.
- [x] Publication source frozen: all580 non-documentation input blobs/modes match the tested source during final documentation preparation.
- [ ] Installed-device migration, actual parent Auth/two-device sync, production content approval, public policy hosting and final release remain separate work.

No APK/AAB or application-package/device task ran. No paid resource, cloud mutation, hosting, account, email or store publication occurred. Monthly services budget remains USD0. This batch changes identity/display metadata and its verification evidence; it does not close remaining product phases.

Main promotion uses an expected-head fast-forward preserving the source commit and final documentation commit. Final published tree bytes/modes are reconciled against all local project files after the update; a documentation-only commit is not counted as a new native run. No reset/clean/force push is used against the historical workspace Git HEAD.
