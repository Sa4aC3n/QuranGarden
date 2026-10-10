# Child alias validation repair — pre-implementation audit

Recorded before implementation on **10 October 2026** under MASTER-PROMPT §24. This is a narrow repair to the existing child create/edit paths, not a new profile schema.

Starting Git SHA: latest independently verified source is `b228a8dcd67c29b51041aa587d7136a0ef544f5b`, with passing source CI `37939233920` and 256 JVM cases. Local Git HEAD is historical `58ef36c3294d7324e97e9212d1e427bbb81fc208`; publication uses the GitHub Git Data API, so local HEAD does not identify the current published source.

Git Status: the two owned Kotlin files are in locally untracked data directories already published remotely. Other tracked changes exist in sync tests/contracts and provenance documents, and many published paths are locally untracked. Preserve all other work; do not reset, clean, or stage the whole checkout.

Current Architecture: `QuranGardenRepository` performs child mutations under its mutex and a Room transaction, with live authorization/cancellation checks at transaction entry and before commit. Child writes update sync revision metadata through SQLite triggers. Family exports are independently validated by `FamilySnapshot.validate()` before portable backup or cloud operations.

Existing Relevant Features: create/edit trim the name and require a 1–40-character nonblank alias. Editing preserves the UUID, creation time, daily quantity, relations, and unchanged-field no-op behavior. Portable names additionally reject ISO control characters. Creation currently relies on `ChildRecord` for blank/length validation; editing repeats blank/length validation in the repository.

Existing Tests: `ChildProfileEditTest` has nine native-SQLite Robolectric cases covering metadata/learning preservation, invalid aliases/identities, future timestamps, entry/precommit authorization, no-op writes, deletion tombstones, and reopening. Existing sync tests validate real family snapshot exports. The current source's tests passed before this repair; new regression cases must run in the root agent's no-packaging native CI.

Known Defects: both repository creation and editing accept an internal ISO control character after trimming. The same stored child then fails family snapshot validation, preventing later backup and synchronization. `AppViewModel.addChild` and `saveChildProfile` currently check only empty/length and would report a repository validation exception through the generic action/storage failure path. The root agent owns that separate input-notice repair; this agent does not change the ViewModel.

Requirement Gaps: local profile aliases must satisfy the existing portable-family contract when first persisted, rather than producing a family that cannot be exported. No alias normalization beyond the existing outer whitespace trimming is required.

Files Expected To Change: `app/src/main/java/com/qurangarden/app/data/QuranGardenRepository.kt`; `app/src/test/java/com/qurangarden/app/data/ChildProfileEditTest.kt`; this audit only.

Files That Must Not Be Touched: original `REQUIREMENTS.md`, `SPEC-KIT.md`, `MASTER-PROMPT.md`; AppViewModel and UI; Room entities/DAOs/schemas/migrations; sync/backup contracts; Quran/meaning/audio assets; CI packaging settings; credentials; files owned by other agents.

Migration Impact: none. Room stays at v2; no schema, enum, snapshot encoding, or revision format changes. Existing records are not rewritten or silently normalized. This repair prevents new invalid aliases; it does not invent a migration for hypothetical legacy names.

Security/Privacy Impact: repository checks run before creating a row or changing existing metadata. Existing transaction authorization checks and sync trigger semantics remain intact. Rejected aliases must not change the child, creation/update timestamps, observable child list, sequence, or revisions. Arabic text, diacritics, spaces inside valid aliases, and ordinary Unicode characters remain unchanged.

Quran Content Impact: none; no religious text or source assets are read or changed by production alias validation.

Implementation Plan:

1. Add one private repository alias validator that applies the existing trim and the exact portable constraints: nonblank, at most 40 UTF-16 characters, and no `Char.isISOControl`.
2. Reuse it at both creation and edit entry, before the transaction, without changing authorization or persistence behavior.
3. Add regression cases over the complete ISO C0/C1 control set for both create and edit. Assert refusal and unchanged durable metadata/revisions, not merely an exception.
4. Exercise ordinary Arabic aliases with diacritics and interior spaces through both repository paths and the actual validated Room family export.
5. Report source inspection separately from native CI. Do not package APK/AAB or publish; the root agent integrates, verifies, and publishes the batch.

Acceptance Tests:

- All internal ISO controls in U+0000–U+001F and U+007F–U+009F are rejected on creation and editing; no invalid profile is persisted.
- Refused creation does not change existing children, observable children, sync identity sequence, or revisions.
- Refused edit preserves all child metadata, its update timestamp, existing progress/session, observable children, sequence, and revisions.
- A trimmed ordinary Arabic alias retains its exact inner text/diacritics when created and edited, and an actual Room family snapshot exports successfully with the same names.
- Existing native regression suites, debug/release compile, lint, R8, and no-packaging checks remain required before source verification is claimed.

Verification status at audit time: **new regression cases not implemented or executed yet**. Source and native results must be recorded separately after implementation.

## Implementation result, recorded after the audit

The repository now reuses `validatedAlias` for creation and editing, retaining the existing trim and enforcing the portable nonblank/40-character/no-ISO-control constraints before Room mutation. No existing profile, schema, asset, or sync contract is rewritten.

Three native regressions were added to `ChildProfileEditTest` (12 cases in the suite): each rejection case iterates all **65** ISO C0/C1 characters at an interior position, checks an `IllegalArgumentException`, and verifies unchanged persisted/profile/revision state. The ordinary-Arabic case preserves diacritics and interior spaces on create/edit and exports through the actual `RoomFamilySyncStore.snapshot()` path.

Local result: UTF-8, literal-control, final-newline, and trailing-whitespace inspection of the three owned files passed. **The three new native tests were not executed locally**; the root agent's source-only CI is still required. No Gradle packaging task, APK/AAB, network permission request, or publication was performed by this agent. The ViewModel input-notice follow-up was reported to the root agent and remains outside this ownership scope.

Root integration: add/edit entry validation now reports INVALID_PROFILE for an internal control character. Both add/edit buttons reject the same invalid input before invoking the repository. The root integrated these UI files within the documented follow-up scope; native CI remains pending for the new source.

## Final source verification — 10 October 2026

Published source `0753e958138a29ecf0a82f896e50453fa90f1077` passed [CI 38068487968](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38068487968). Independently downloaded XML reports confirm **259 JVM cases in 34 suites**, zero failures/errors/skips, including all **12 ChildProfileEditTest** cases and the three new alias regressions. The completed job logs confirm 88 Python fixtures passed. Debug/release and AndroidTest source compilation, both lint variants (0 errors, 0 warnings, 15 informational findings each), R8 and no-packaging checks passed. Room schemas 1/2 matched local original bytes. Device and package jobs were skipped; no APK/AAB was created. [The exact receipt](CLOUD-CONFIGURATION-VERIFICATION-2026-10-10.json) records source and ZIP digests.

Hosted [anonymous HTTP evidence](../backend/supabase/public-http-verification-2026-10-10.json) confirms six checks passed. Real parent Auth/email confirmation, authenticated HTTP lifecycle, two-device synchronization, hosted pages, device acceptance and production content approval remain separate, incomplete checks.
