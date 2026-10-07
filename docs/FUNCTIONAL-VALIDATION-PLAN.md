# Functional integration validation plan

Date: 2026-10-07. Scope: the functional local Android increment described in
[FUNCTIONAL-IMPLEMENTATION-AUDIT.md](FUNCTIONAL-IMPLEMENTATION-AUDIT.md).
This checklist describes required evidence, not executed or passed checks.
Record the exact tested commit, CI run, commands, test counts and artifact hash
in the implementation report. Preserve the original product contracts.

## Build and source gate

- Run source/content gate tests, `:core:model:test`, Android unit/repository tests,
  debug assemble and lint with the pinned toolchain. Inspect the actual merged
  manifest for one WorkManager initialization path. Archive only artifacts from
  that successful commit; source compilation alone is insufficient.
- Verify official Quran acquisition succeeds before producing the functional
  debug artifact. A checksum-consistent synthetic test fixture must never become
  the application dataset. Record the publisher URL, retrieval time, original
  notices, original bytes and checksums separately from test fixtures.
- Production promotion must remain blocked while any mandatory audio, meaning
  or purpose-card provenance/review is missing. A usable debug text-learning
  increment does not imply a signed production release or all product phases.
- Fresh schema v1 is not a migration test. Keep the exported Room schema, avoid
  destructive fallback and require upgrade/relationship tests before any later
  schema version ships.

## PIN, authorization and lifecycle

| Trigger / test | Required observable result |
| --- | --- |
| New installation creates a six-digit PIN | Only a salted PBKDF2-SHA256 credential is serialized; no plaintext PIN in preferences, Room, logs, saved state or backup. Hash parameters meet the public iteration/salt limits. |
| Wrong PIN, fifth failure, process recreation, retry | Failure counts and lock timestamp survive recreation. Five attempts lock for five minutes; an otherwise correct PIN cannot bypass an active lock. Exact expiry allows another attempt. |
| Two parallel PIN attempts | Serialize the entire vault read, verification and durable write. Counts cannot be lost by concurrent reads of old throttle state. Grant authorization only after the latest metadata commit succeeds. |
| Corrupt ciphertext, malformed credential, missing keystore key or failed write | Keep parent operations locked, show a localized storage/recovery error and preserve existing bytes. Never reinterpret corruption as first-time setup or silently clear credentials. |
| Parent opens settings then app backgrounds or process dies | Clear parent authorization, pending destructive confirmation and pending verification gate. Restored UI does not inherit an authenticated parent session. Screen rotation policy must be documented and tested separately. |
| Back navigation, direct handler call or parent deep link | Authorization is checked inside every parent mutation/handler, not solely by visible navigation or a boolean supplied by the UI. There is no debug PIN/recovery bypass. |
| Existing PIN with no child profiles | Adding a child still requires parent authorization. An empty profile list does not grant setup privileges. |
| Child/session changes while a verification PIN is pending | Bind authorization to child ID and immutable session identity; cancel stale gates. A successful PIN for session A cannot complete session B. |

PIN entry uses ephemeral UI state. The gate clears its caller's `CharArray`;
screens must also clear entered strings when submitted, dismissed or backgrounded.
Exception messages and credential fields must not be exposed as UI text.

## Child-owned persistence and selection

- Use generated Room adapters with SQLite, not map substitutes, to demonstrate
  two children learning the same ayah without sharing progress, recall attempts,
  sessions, plans or garden unlocks. Composite-key unit tests are insufficient.
- Exercise a child switch while repository reads are suspended. Commit results
  only to the requested child; cancel or discard stale UI loads. Clear prior
  child progress/session/unlocks before displaying the next profile.
- Delete child A behind parent authorization. Confirm only A's mutable records
  cascade, while B, canonical Quran assets, the parent PIN and global preferences
  remain. Switch selection to a valid surviving child without stale session data.
- Reopen a file-backed database and restore the selected child's plan, progress,
  session and unlocks. Missing selected-child IDs must fall back safely. Unknown
  enum/state values or invalid session metadata must produce a controlled error,
  rather than an uncaught composition exception or a fabricated completed state.
- During persistence failures, retain previously committed data and prevent the
  UI from presenting an unsaved success. Normal startup never deletes or reseeds.

## Recall, linking and scheduling

- Traverse WHY → LISTEN → SEE → optional verified UNDERSTAND → REPEAT → PRACTICE
  → RECALL → CONNECT → VERIFY → COMPLETE. Skip UNDERSTAND only when no reviewed
  meaning is available; do not substitute a generated explanation. Generic WHY
  copy must not claim to be a sourced daily religious card.
- Repeated listening and unchecked/failed recall cannot produce memorized,
  stable or mastered progress. Actual completion requires hidden-text recall,
  connected recall and fresh parent confirmation of the child's recitation.
  The UI must explain that assessment is family-guided; it is not automatic
  tajweed, speech recognition or validated recitation scoring.
- Reveal text during recall, rotate/recreate, then try the success action. The
  assisted attempt must not become an unassisted success just because local
  Compose state reset. Require a new explicit hidden-text attempt and preserve
  the relevant assistance/retry policy across restoration.
- Test linking on first and last ayahs and on a one-ayah passage. Use an actual
  neighboring source ayah where available. Repeating the same isolated ayah is
  not evidence of a connection; never invent a preceding/following reference.
- Keep single-ayah sessions single-ayah until passage completion supports
  explicit evidence for each credited ayah. Displaying a range must not imply
  that all its ayahs were saved if only `rangeStart` was credited.
- Assert algorithm version 1, intervals 0/1/3/7/14/30 days and the exact due-time
  boundary with a fixed `Clock`. Early additional success does not increment
  credit or move the due date; failed recall returns to immediate review care.
- The visible review queue must contain actual persisted due records for the
  selected child, with overdue weak material prioritized. Refresh on resume and
  relevant time/date changes, and demonstrate an idle screen crosses a due
  boundary. Calculate queue state in the ViewModel/domain with an injected clock,
  rather than sampling `Instant.now()` only when a composable happens to recompose.
- Missing a day never deletes achievements or displays punishment/streak-loss
  copy. Persisted earned unlocks survive later review failure. Repeating a row
  or an already committed attempt cannot issue the same child milestone twice.

## Replay, restart and transaction evidence

- Use a stable session-derived event ID, created outside the review engine.
  Repeated completion, double taps, concurrent identical events and completion
  after reopen must preserve one recall credit and one eligible unique unlock.
- Completion must atomically commit the attempt, updated progress, garden unlocks
  and completed-session timestamp. Inject a failing state transition/storage
  operation and verify all changes roll back, leaving the VERIFY session intact.
- Replaying an existing event must match its child, ayah, evidence and original
  occurrence time. Reject ID reuse with altered evidence or ownership. Do not
  replace the original completion timestamp with the replay's current time.
- Restore every session step after process death. A restored VERIFY step needs
  new parent authorization; a restored COMPLETE step displays committed results
  without issuing another award. Restart does not advance steps automatically.
- Persisted session references must be checked against the verified catalog,
  not only positive-number `AyahKey` bounds. Source unavailability disables
  learning/verification without erasing child progress.

## Religious source and audio integrity

- Load original publisher bytes only. Require strict UTF-8, source/version,
  SHA-256, exactly 114 sourced surahs, publisher counts/offsets, complete ordered
  unique ayah keys and nonempty exact source strings. Preserve original notices
  and source bytes; no trimming, normalization, correction or generated fallback.
- Corrupt one payload byte, manifest field, order or verse count. The app must
  show a localized source-unavailable state and prevent a learning session.
  A failed load must not be cached as a successful catalog.
- Display Arabic Quran text with separate readable typography, RTL semantics,
  scaling and respectful placement. The English surah transliteration is not a
  translation or simplified meaning. Source/license attribution must be readable
  and its Tanzil URL must be an actual working link.
- If audio becomes available, require documented authorized usage. Any optional
  network toggle must be parent-controlled, durable and off before consent.
  Core text/progress flows remain available offline, and playback alone never
  grants credit. Do not claim download/offline audio support until it works.

## Device acceptance and honest delivery

Run the critical onboarding, child selection, Quran display, recall/linking,
parent verification, review and deletion paths in Arabic RTL and English LTR.
Check large fonts, small screens, screen-reader labels, touch targets, background,
rotation and restart. Static string parity cannot establish these behaviors.

Report separately: checks executed and passed, checks not run, defects/blockers,
debug APK link/hash and implemented feature scope. Do not call the complete
77-state product, licensed audio library, 365 reviewed cards, optional sync or
production release finished on the strength of this increment.

## Prepared real-device flow

`app/src/androidTest/java/com/qurangarden/app/FunctionalFlowTest.kt` contains one
cohesive instrumentation case that uses the real Activity/ViewModel, original
bundled asset loader, file-backed Room, AndroidKeyStore and encrypted PIN vault.
It covers initial source availability, PIN setup, family-guided completion,
missing parent observation, assisted-recall restoration, wrong-PIN plan denial,
child switching with an unfinished session, committed progress and background
authorization loss. It captures Arabic/English garden images for manual review;
screenshots alone do not assert layout or translation correctness.

Run on an isolated fresh debug installation:

```bash
./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.qurangarden.app.FunctionalFlowTest
```

Its reset operations exist only inside `androidTest` and enforce the `.debug`
package. They clear that test installation's database, preferences and PIN key
before the single flow, never production startup. Screenshot artifacts include
Arabic listening, Arabic Quran browsing and Arabic/English garden views. They
use AGP's `additionalTestOutputDir` instrumentation argument so AGP collects them
before uninstalling the test application; the app's external-files directory is
only a fallback. Execution, device/API, results and actual images must be
recorded in `FUNCTIONAL-PREVIEW-REPORT.md`; preparing this test is not a passed
instrumentation run or evidence of the full acceptance matrix above.
