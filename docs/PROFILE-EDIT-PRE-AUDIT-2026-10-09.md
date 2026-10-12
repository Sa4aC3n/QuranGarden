# Parent-authorized alias and age editing: pre-implementation audit

Date: 2026-10-09. This is a narrow Phase 2 profile follow-up, not closure of the complete profile or weekly planning contract.

Starting Git SHA: the published source baseline is `641aada` on `main`; native CI `37936212540` is still pending at audit time. Local Git HEAD is historical metadata, and many files appear untracked locally although they have already been published through the GitHub Git Data API.

Git Status: the shared worktree contains the previously published implementation and unrelated local Git tracking differences. This batch must not stage, reset, remove, or overwrite other agents' work.

Current Architecture: Compose requests actions through `AppActions`; `AppViewModel` owns foreground parent grants and their security epoch; `QuranGardenRepository` owns atomic Room mutations. Room v2 already stores child alias, age band, immutable child ID, creation/update timestamps, and daily quantity. Child foreign keys own progress, sessions, attempts, journeys, habits, companions, and rewards. Sync metadata is touched by existing database triggers.

Existing Relevant Features: parents can create and delete local profiles, alter daily quantity, and select a child. Fresh parent authorization guards run at transaction entry and before commit for those mutations. `QuranGardenDao.upsertChild` uses Room `@Upsert`, preserving child-owned foreign keys rather than replacing their parent row. Profile alias is optional pseudonymous metadata; there is no photograph or exact birthday collection.

Existing Tests: native-SQLite Robolectric repository tests cover child isolation, progress, attempt deduplication, cascades, parent-guard rollback, and database reopening. Sync tests cover revisions, snapshot merge, and preserved identities. This batch adds repository regression tests against the generated Room adapters rather than a mock map.

Known Defects: no existing child alias/age editing action or dialog is available. The header places both language chips and the reading-settings button on one row, risking overflow on narrow displays with large system font settings.

Requirement Gaps: existing-child alias and age editing is missing. Per-child language, preset avatar, weekly schedule, starting point, and full parent reports remain outside this batch and must not be reported complete.

Files Expected To Change: `QuranGardenRepository.kt`, `AppState.kt`, `AppViewModel.kt`, `AppScreen.kt`; new localized `profile_edit_strings.xml` files in values, values-ar, and values-en; a new native Room repository profile-edit test suite; this audit and a source verification note.

Files That Must Not Be Touched: original `REQUIREMENTS.md`, `SPEC-KIT.md`, `MASTER-PROMPT.md`; Quran and religious content assets; schemas, schema version, migrations, unrelated feature controllers, Supabase provisioning, signing, and packaging configuration.

Migration Impact: none. Only existing `ChildEntity` fields are changed; Room remains at v2. Child ID, original creation timestamp, daily quantity, and all related records are preserved.

Security/Privacy Impact: alias editing requires an unexpired foreground parent grant. The request captures the current security epoch and child identity. A background transition, lock, profile switch, renewed grant, stale dialog, or expired grant must discard or refuse the draft, and the mutation checks the same captured authority before and after the database write. Alias is trimmed and must be 1–40 characters. Age is chosen only from the typed supported `AgeBand` values. There is no photo upload or collection of new personal fields. Update timestamps advance monotonically for merge ordering, including after restoring a future timestamp. Sync triggers must record the profile edit; a rolled-back edit must not leave revision metadata.

Quran Content Impact: none. Editing profile metadata neither modifies Quran text nor resets learning/session evidence or awards progress.

Implementation Plan:

1. Add `updateChildProfile(childId, alias, ageBand, commitGuard)` using an existing-child lookup and `@Upsert` within the guarded Room transaction. Preserve all untouched fields and advance the profile's update timestamp.
2. Add a typed edit request carrying child ID, security epoch, and a unique ID for each opening. Parent actions open/cancel/save this dialog, and grant invalidation clears it. Save checks the request still belongs to the current grant, exact dialog opening, and child before calling the guarded repository.
3. Add a localized scrollable alias/age edit dialog with accessible minimum touch sizes and confirmation. Move the reading-settings header button to a separate row while preserving hidden-recall exclusion.
4. Add meaningful native Room tests for preservation, child isolation, invalid inputs, missing children, entry/precommit revocation rollback, monotonic timestamps, sync revision metadata, and reopened persistence.
5. The root agent publishes this checked batch directly to `main` and executes no-packaging native CI. Device interaction remains a separate acceptance gate; no APK or AAB is generated.

Acceptance Tests: renaming or changing age preserves the exact child ID, creation time, daily quantity, attempts, progress, session, earned unlocks, journey/habit/companion records, and the other child's metadata/history. Invalid blank/overlong aliases and deleted child IDs cause no writes. Revocation at either authorization check rolls back profile fields and sync revision. A future profile update stamp still advances by at least one millisecond. Reopening a file-backed database keeps the edited alias and age. Source verification and actual device proof must be reported separately.
