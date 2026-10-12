# Child onboarding integration — 12 October 2026

## Phase and source identity

**Phase:** bounded Phase2 onboarding integration, reusing checked Phase7/12 settings and plan records. **Status: PASS for this bounded source integration.** Wider Phase2, the full product and installed/device acceptance remain PARTIAL.

Starting published main: `554ff2f385429033969e254b4cd977484133b397`, tree `65f56e92803da9a3e7f155790ac0e2f5e381775c`. First source candidate: `005b6269139945a07e8d32899afbcf75ff60e9cc`, tree `04e8ba576ea81fa1cf7c8678490cc5d84f0763cf`. Corrected source: `21375f39cffad53d25f0bf1506b3650d96d76f27`, tree `ef8f7f31efeb5c963a4eecac0ac23a0a80d53f68`, verified on `work/child-onboarding-2026-10-11` before main publication. The final documentation commit preserves every tested native-input byte and mode. The [pre-implementation audit](CHILD-ONBOARDING-PRE-AUDIT-2026-10-11.md) was written before source edits; implementation began on11 October.

## Implemented

- New installations show welcome and parent introduction before the existing six-digit PIN setup. Language selection persists through the existing parent/device preference. Existing PIN installations bypass these first-run pages.
- The first authorized parent session with no children opens child setup. Parents can also add another child from Parent Zone. The private draft progresses through identity/preferences, daily/weekly routine, and factual confirmation.
- Identity includes alias, age band, inherited/Arabic/English child language and the four existing local avatar presets. Routine includes daily quantity1–10, optional canonical single-surah start/end, memorization/review weekdays and optional weekly goal1–70. Plan-off creation works without the Quran catalog.
- The existing packaged reader is disclosed as Mishary Alafasy, Hafs, with MP3Quran as the audio source. This is a truthful description of the sole existing reader, not an additional-reader selector or availability guarantee.
- Final save creates the child and selected optional records in one protected Room transaction. No row exists while navigating the draft. Storage supplies creation/update timestamps and rejects any existing or historically used child UUID.
- Creation is bound to canonical UUID, unique request UUID and security epoch. Parent grant and cancellation are checked at transaction entry and precommit. Cancel remains available during saving; replacing/cancelling the request rolls back an uncommitted operation. Lock/background/expiry clear drafts. A fresh grant cannot reuse an old request.
- After database success, the new child is selected and Parent Zone locks. Selecting the child is a subsequent UI preference write, not part of the Room transaction. A repeated draft cannot create a duplicate child.

## Reused existing

PIN hashing/vault/throttle/lifecycle, Room ownership and revision tracking, ChildSettings and MemorizationPlan validators, canonical QuranCatalog, local avatar presets, independent child language, existing-child editor, plan-aware journeys, Snapshotv2/v1 import and the encrypted backup envelope remain in use. Existing create/edit APIs are preserved. Shared draft/field controls replace duplicated presentation values while retaining the editor's no-op comparison and stored plan timestamp.

## Fixed during review

Creation rejects uppercase UUID spellings before mutation, preventing case-sensitive history lookup from accepting an equivalent deleted identity. First-run reading settings can no longer remain hidden and divert the post-PIN child setup. Introductory scroll layouts receive bounded screen constraints; PIN retains its existing Page scroll. Hardware Back routes intro/PIN pages through the existing handler. Opening a fresh child request clears an old Saved notice.

The first native run found one new test assumption error: source and restored backup lists contained the same complete records/stamps in different order. The correction changes only the new test to compare full lists sorted by stable identity, preserving multiplicity, cardinality and every payload/stamp. It also checks child records after repeated restore. No production codec, repository or sync behavior was changed for this repair.

## Files changed

The source candidate contains17 scoped paths:10 modified and7 added;646 baseline blobs/modes stay identical, with no missing path or mode change.

- Repository and new actual-Room `ChildCreationRepositoryTest`.
- AppState/AppViewModel/AppScreen, additive ChildOnboardingState, ChildOnboardingDialog and OnboardingScreens, and shared ChildProfilePlanDialog controls.
- MainActivity only for first-run Back routing; existing FunctionalFlowTest source for the welcome/intro and staged creation path.
- Default/Arabic/English string resources:27 matching new entries per locale.
- The dated pre-audit and three new source test classes; final reports/status documentation are a separate publication step after proof.

## Migrations and compatibility

None. Room remains version3 with13 tables. The raw v1/v2/v3 exports, migrations, all existing entities, Snapshotv2 codec, accepted v1/v2 backups, kind ordinals, encryption envelope and authentic v1 fixtures remain byte-identical. Existing children receive no new settings or plan rows. New optional-null records remain absent unless explicitly supplied through the repository API.

## Tests added

37 new source cases, retaining all prior387 cases:20 actual Room/native SQLite creation tests,8 live request/role/epoch state tests and9 shared-draft tests using the packaged canonical catalog. They cover all optional creation shapes, storage timestamps/revision counters, malformed owner/range/value/source rejection, cancellation/revocation rollback, duplicate/concurrent submission, historical/deleted/case-alias identity rejection, sibling learning/session/journey isolation, database reopening, encrypted backup/repeated restore, missing-source opt-out, malformed range/goal/masks, editor no-op and independent drafts.

## Commands and verification

Local Python safety fixtures completed88 cases. Local `python3 tools/verify_baseline.py --root .` and `python3 tools/check_no_apk_ci.py --root .` passed. Native compilation/tests/lint/R8 execute in the existing GitHub workflow; no local SDK/Gradle execution is inferred.

```text
compileDebugKotlin compileDebugJavaWithJavac
compileDebugAndroidTestKotlin compileDebugAndroidTestJavaWithJavac
testDebugUnitTest
compileReleaseKotlin compileReleaseJavaWithJavac
lintDebug lintRelease minifyReleaseWithR8
```

The workflow first audits this real task graph with `--dry-run`, then runs its normal `clean` verification command and checks generated outputs. It does not package/install the app on push. Wrapper verification and the separate production-provenance result remain part of the unchanged workflow.

**Corrected native result: PASS.** [CI38212984236](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38212984236) completed successfully at `2026-10-12T06:42:31Z` for exactly the corrected source/tree above. Root and a separate reviewer independently inspected the genuine downloaded reports: **424 JVM tests in48 suites, zero failures/errors/skips**, preserving all prior45 suites/387 named cases with their exact multiplicities. The completed logs confirm88 Python cases, debug/release and AndroidTest source compilation, lint with zero errors/warnings and20 informational hints per variant, R8 mapping, the actual task-graph gate and generated-output no-APK gate. Device and packaging jobs were skipped; AndroidTest source compilation is not device execution.

Artifact `11730047793`, `quran-garden-verification-reports`, is9302279 bytes with126 safe unique entries and SHA256 `dcb43deadd055a975d2902c96c7b81017e98e093423aedd3ff9da06e842b1c62`. No APK/AAB entry exists. Actual compiler exports for Room1/2/3 remain byte-identical, with Room3 identity `5e35de9b05ea6329f3f3dea55db9cf38` and13 tables. The [machine-readable receipt](CHILD-ONBOARDING-VERIFICATION-2026-10-12.json) separates these successful results, the failed intermediate run and remaining acceptance limits. Production religious-content approval remains BLOCKED.

## Separate failed-run history

[CI38211639211](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38211639211) at first candidate005b626 completed failure on `2026-10-12T06:21:02Z`. Both production variants and AndroidTest source compiled; Python88 and graph/source gates passed. Actual XML contains424 tests/48 suites with one failure and zero errors/skips. All prior387 named cases passed; the only failure is the new unordered-list assertion described above. Artifact11730170715 is155594 bytes, SHA256 `dd88e77175ae6e0940d098c6afe615157dd2e87d357ea6f4e923608f31870f76`. Device/package jobs skipped. No successful lint/R8/output completion is claimed for this failed run. Its corrected test SHA256 is `b408d8e63c42ff02e3203725296742f18d9ff37667c5e03645a18dd845e7288b`; repository SHA256 remains `235b8685bd32835dee8ac85c3237195f9277f4eb68c1c411b75e5c8fcde337a2`.

## Quran integrity and privacy/security

No Quran text, meanings, timing/index, asset checksum, provenance or religious approval changed. Enabled plans require canonical ayahs; UI guidance fabricates no religious content. Production content approval remains BLOCKED. No PIN/auth/encryption implementation, Supabase config/schema/resource, privacy data flow, permission, cloud consent or publisher metadata changed. There is no photo picker/upload, account creation, email, analytics or new network action. Service budget remains USD0/month; no paid resource was enabled. No APK/AAB or device task ran.

## Acceptance and remaining/deferred scope

- [x] Guarded atomic creation, ephemeral staged UI and existing API/editor preservation are implemented.
- [x] AR/EN/default resource parity and source/no-APK checks pass.
- [x] Corrected exact-source native tests/compile/lint/R8 and genuine artifact/schema/output evidence passed before main publication.
- [ ] Installed first-run/editor/Back/large-font/RTL/process-death/upgrade acceptance is separate and waits for an explicit package request where installation is needed.
- [ ] Wider Phase2 remains partial: additional ranges/readers, photos or earned avatar customization where appropriate, and age-adaptive presentation are not included in this slice.
- [ ] Connected recall/linking/consolidation, garden/rewards/reports/challenges, approved child content, actual authenticated/two-device sync, public privacy/deletion hosting and final release acceptance remain open in the roadmap.

## Git diff summary and next safe phase

The final source correction is one new test path; all production bytes are identical to the first candidate. Main publication uses an expected-head fast-forward after successful proof, preserving the implementation and correction commits followed by the final documentation snapshot. All559 frozen CI/native-input blobs and modes are compared against the tested source before publication, and the complete published tree is reconciled with the local files afterward. No reset/clean/force push is used against the historical workspace Git HEAD.

The next safe functional batch is a fresh Phase5 audit for distinct connected-range evidence with parent confirmation. Existing single-ayah recall counts and historical journeys must not be relabelled as proof of consolidated passage recall. Any new schema/snapshot version needs additive migration and authentic pre-change v2 compatibility capture. See [remaining implementation plan](REMAINING-IMPLEMENTATION-PLAN.md).
