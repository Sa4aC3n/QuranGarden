# Phase 2 local storage implementation

Date: 2026-10-07. This report covers the data adapter only. Parent authorization, UI navigation and PIN entry are separate integration boundaries.

## Implemented behavior

`AppDatabase.create(context)` opens Room database `quran-garden.db`, schema version 1, without seeds, startup clearing or destructive migration. Schema export is enabled; the app Gradle processor configuration must write the generated schema to `app/schemas` and retain it in source control. A future version requires an explicit tested migration.

The five mutable tables contain aliases/age bands/daily quantities, child-scoped ayah progress, immutable recall events, one resumable session per child and durable garden unlocks. All owned-data reads, updates and deletes include the child identifier. The sole profile enumeration query supplies the local profile picker. Composite progress identity is `(childId, surah, ayah)`; owned tables reference `child_profiles` using foreign keys with deletion cascades.

`QuranGardenRepository` performs database work on `Dispatchers.IO`. Child creation generates stable UUIDs; aliases are trimmed and limited to 40 characters; daily quantity is limited to 1–10. Its `children` StateFlow refreshes from committed profile rows. Consumers must await the first `listChildren()` before resolving an initial profile because the flow starts empty. The root ViewModel owns selected-child/language preferences and checks parent authorization before profile/plan/deletion actions.

Recall recording runs in a Room transaction: check ownership, reject reused identifiers with different evidence, insert one immutable event, invoke versioned `ReviewEngine`, persist progress, derive milestone unlocks and commit. An identical event replay returns `applied=false` without changing progress or rewards. An identifier already owned by another child is rejected. Invalid/out-of-order domain evidence rolls back the inserted event as well as progress. Earned unlocks are keyed by `(childId, ruleId)` and retained after a later difficult review.

Resumable session rows validate the domain step enum; `COMPLETE` requires recall, linked recall, parent confirmation and a durable completion timestamp. `completeSession(childId, startedAtMillis, completedAtMillis)` checks the current session identity and `VERIFY` evidence, then commits completion, recall and rewards in one transaction. Its event identifier derives from the persisted child/session/current-ayah identity. Replaying an existing completed session uses its original saved timestamp even if the caller supplies a new time; a changed session identity fails before mutation. The caller must obtain fresh parent authorization for initial completion. A session credits the current `(surah, rangeStart)` ayah rather than automatically crediting its entire range. Timestamps persist at millisecond precision. The immutable Quran payload is outside this database and is unaffected by child deletion.

## Parent credential storage

`PinVault` encrypts the caller's serialized hashed-credential/throttle JSON with AES-256-GCM under an AndroidKeyStore key. Its envelope includes a random IV and format version; authenticated additional data binds the ciphertext to this credential format. PIN hashing and attempt policy are provided by the pure core module. No plaintext PIN is written by this adapter.

Synchronous preference commits make failed-attempt counts and lockout deadlines durable before the next attempt. Reads authenticate the ciphertext; corrupt envelopes, wrong tags or missing keys throw `PinVaultException` and never become a fresh unconfigured state. Writes authenticate an existing record before replacement. Clearing requires the caller's explicit parent-authorization flag. The root ViewModel remains responsible for fresh authorization and background locking; repository mutation methods alone are not an authorization system.

Android backups are disabled in the existing manifest. Keystore keys are not exported or printed.

## Verification and limits

Added 14 Robolectric tests using generated Room adapters and native SQLite: independent aliases/plans, child isolation, session ownership, transaction rollback, sequential/concurrent event deduplication/evidence ownership, parent-unconfirmed recall, durable milestone retention, foreign-key cascade isolation, invalid plans, rejected session identities, atomic completion/rollback and reopening the same on-disk database without data loss or duplicate recall/completion.

Added five vault tests using actual AES/GCM with an injected JVM test key: encrypted metadata/throttle persistence, authenticated corruption rejection, lost-key fail-closed behavior, authorized clearing and rejection of a plaintext PIN field. These do not certify real-device AndroidKeyStore enrollment or parent-screen behavior.

At adapter handoff, `git diff --check` passed. Android compilation and these tests await the root integration run with Room 2.8.5, annotation processing, Android test resources and Robolectric 4.16.1. A passing source check alone is not a passing database test or completed phase. Real-device Keystore, process/background lifecycle and complete parent-gate checks remain integration validation.

## Executed integration evidence

The handoff paragraph above describes the earlier unexecuted state. Run37623744502 at `91562dac8e031f7b82ebc93d171cad7341bfb29e` subsequently compiled generated Room adapters and passed all14 repository tests and5 vault tests as part of75 JVM/Android unit tests. The API35 emulator flow also passed real AndroidKeyStore enrollment/encrypted PIN storage, two-child isolation, actual persisted recall, wrong-PIN/direct plan denial, assisted-recall protection across Activity recreation, saved-session switching and background authorization loss. Exported schema1 is checked in. See `FUNCTIONAL-PREVIEW-REPORT.md` for the delivered artifact and latest screenshot evidence. Full process-death restoration across every step, future-schema migration and all physical-device/parent-screen cases remain outside this narrower verification.
