# Child onboarding integration — pre-implementation audit

## Starting Git SHA

Published `main`: `554ff2f385429033969e254b4cd977484133b397` (tree `65f56e92803da9a3e7f155790ac0e2f5e381775c`). The existing native-source proof is `2ab301c6ea4878f890eee9e1318a5f373af0702b`, CI38125611215: 387 JVM/45 suites and 88 Python, compile/lint/R8 and no-APK gates passed; device and packaging skipped. Its final documentation/compiler-schema publication changed no tested production inputs.

## Git Status

The workspace's historical local HEAD is `58ef36c3294d7324e97e9212d1e427bbb81fc208`. `git status --short` therefore contains already-published modified/untracked files. Those are preserved. Publication uses a complete blob/mode inventory against the real GitHub tree, with expected-head fast-forward updates; never reset, clean, or force-push. The previous completed inventory matched all 656 files. Remote main was independently read again before this audit and still equals the published starting SHA. Capture the current inventory before source edits and preserve external changes if main advances.

## Current Architecture

Native Compose presentation calls AppActions/AppViewModel, backed by Room repositories. Room v3 has 13 tables and unchanged historical v1/v2 exports. DataStore contains parent/device display preferences and selected child; PIN and sessions use their existing protected stores. QuranCatalog is validated, read-only source data. ChildSettings and MemorizationPlan are optional owned records; Snapshot v2 accepts v1/v2.

## Existing Relevant Features

The app awaits storage before first-run decisions, supports AR/EN, PIN setup/unlock/throttling and background expiry, multi-child isolation, alias/age creation, an atomic existing-child settings/plan editor, four local avatar presets, daily quantity 1–10, a canonical single-surah range, weekday masks, an optional weekly target, and plan-aware future journeys. The parent editor's drafts are ephemeral and bound to a live request/epoch. Existing single-reader audio/catalog and content-provenance limitations remain unchanged.

## Existing Tests

387 passing native JVM tests include ChildProfileEditTest, ChildProfilePlanRepositoryTest, ChildLanguageStateTest, PlanJourneyRepositoryTest, migration and sync/legacy-fixture suites. AppPreferences has real DataStore persistence tests. AndroidTest source compiles but installation/device tests are outside the current authorization. Python safety/provenance/no-APK checks remain at 88. Reuse all existing tests; add genuine transaction/persistence and request/navigation coverage for this scope.

## Known Defects

No new verified storage corruption is known. The current first-run experience goes directly to PIN; ParentPage's ChildForm saves only name/age. A parent must subsequently open a separate editor to choose language/avatar/quantity/range/weekdays/goal. Creating then editing in two commits would expose incomplete onboarding and is not an acceptable implementation of atomic creation.

## Requirement Gaps

REQUIREMENTS §14 onboarding and §16 parent controls, SPEC-KIT child ownership/storage/localization, and MASTER-PROMPT §17/18/24 require a coherent child setup flow. This batch adds a first-run welcome/parent introduction before the existing PIN and staged new-child identity/preferences, single-surah plan, and confirmation. The available reader is presented honestly as the current default; additional readers, photos, age-adaptive UI and multiple ranges are outside this slice.

## Files Expected To Change

- `app/src/main/java/com/qurangarden/app/data/QuranGardenRepository.kt`; new actual-Room child-creation tests.
- `app/src/main/java/com/qurangarden/app/feature/AppState.kt`, `AppViewModel.kt`, `AppScreen.kt`; new small onboarding/request models and tests as needed.
- `app/src/main/java/com/qurangarden/app/MainActivity.kt` only to route first-run hardware Back through the existing handler; explicit screen Back and draft cancellation remain available.
- `ChildProfilePlanDialog.kt` and an additive onboarding screen if needed, reusing existing validated plan controls and preserving the editor.
- The default/Arabic/English string resources and existing Android flow source tests affected by first-run navigation.
- README/status/roadmap/contract/release documentation and a dated implementation report/receipt after exact-source verification.

## Files That Must Not Be Touched

The original three contracts, Quran/meaning/audio assets and provenance, canonical text, timing/index/source checksums, Room v1/v2/v3 entity definitions and schemas, migrations, ReviewEngine/JourneyGenerator, PIN/Keystore/throttle/auth/encryption implementations, snapshot codec/envelope/fixtures, Supabase SQL/config/resources, and CI/no-APK gates. No credentials, generated cache, signing material or local SDK settings are published. Privacy data flows are unchanged; the existing privacy draft remains a draft.

## Migration Impact

None: reuse existing Room v3 child/settings/plan tables and Snapshot v2. Existing children receive no new defaults or configuration writes. New draft UUIDs are generated once in the controller; creation rejects existing or historically used/deleted identities. A child and selected optional records commit in one transaction. Creation time and stored record timestamps are generated by storage, not accepted from the UI draft. Selecting the saved child is a separate UI preference after database success; cancellation never creates a partial profile.

## Security/Privacy Impact

No added accounts, permissions, photos, network requests or analytics. Alias/age/language/local avatar/plan remain in existing owned records. Creation checks the live parent grant, security epoch, request ID and draft child ID; the storage guard and coroutine cancellation are checked at transaction entry and before commit. Cancel/back/background/expiry invalidate private drafts. Duplicate submissions cannot create another child or reuse a tombstoned ID. Parent/PIN views retain parent language. Existing installations with PIN bypass first-run welcome.

## Quran Content Impact

None. An enabled plan must resolve every requested ayah in the existing canonical catalog. Source-unavailable creation remains possible with the plan disabled. UI headings and guidance introduce no religious quotations/interpretations. Single-reader scope and production content-approval blockers are disclosed rather than expanded without evidence.

## Implementation Plan

1. Add a protected atomic new-child/configuration repository operation while keeping the existing create/edit APIs compatible.
2. Bind an ephemeral creation request to UUID/requestId/epoch and invalidate it on cancellation, parent-lock and navigation changes.
3. Add welcome/parent introduction for new PIN setup, staged child identity/preferences, plan and final confirmation; reuse plan widgets and present the sole existing reader accurately.
4. Add actual SQLite persistence/isolation/rollback/retry/identity/backup tests and meaningful state/request/flow-source checks. Preserve prior suite coverage.
5. Run Python/source safety and real native compile/test/lint/R8 in the default non-packaging CI, independently inspect its artifacts and generated Room schemas, update the scoped evidence and publish checked work incrementally to main.

## Acceptance Tests

- Complete/default/settings-only/plan-only new creation survives reopen and snapshot round-trip with the same stable UUID and optional records.
- Wrong ownership, noncanonical range, invalid values, unavailable source with plan enabled, existing/tombstoned identity and duplicate submission cause no partial rows/revisions/sequence changes.
- Entry/precommit authorization rejection and cancellation roll back all owned data and do not publish a child to the repository flow.
- Another child's progress/session/journey/configuration, existing schema exports, codec vectors, content and security assets remain unchanged.
- Parent can cancel or go back without saving; new/revoked requests cannot reuse an old draft. Existing PIN installations bypass welcome; AR/EN and independent child language continue working.
- Native compilation/tests/lint/R8 and actual no-APK graph/output gates pass for the exact source. Installed flow, additional reciters, wider Phase2/5 work, production content and final release acceptance remain separate open requirements.
