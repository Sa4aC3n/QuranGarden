# Family backup and synchronization

The application stays usable without a cloud account. Export, restore, account setup and
synchronization are parent actions. The parent gate is checked again before committing a
restore; expiry, revocation or coroutine cancellation rolls back the complete transaction.
Cancellation is checked inside the transaction and immediately before it can commit, even
if the parent has already unlocked the screen again.

## Portable encrypted backup

The `.qge` file uses AES-256-GCM and a separately chosen 12–256 character backup
passphrase, derived with PBKDF2-HMAC-SHA256 (210,000 iterations and a fresh 16-byte salt).
Every export generates a fresh 12-byte IV. The format version and fixed KDF parameters are
authenticated as associated data. A wrong passphrase or altered/truncated file fails before
the payload is parsed. The caller clears its passphrase array after the operation. The backup
passphrase is never the six-digit parent PIN and is not retained for background work.

The allowlisted binary payload contains child UUIDs/aliases/age bands/daily quantities, progress,
immutable recall evidence, session checkpoints, earned unlocks, daily journeys and their
steps, parent habit preferences, passive-listening cursors, revisions and deletion markers.
It excludes the parent PIN and credential hash, Keystore keys, login/refresh tokens, audio
files/recordings, publisher Quran/meaning/card payloads and device language/selection.
Snapshot v2 additionally carries each child's optional interface-language override, local
botanical avatar identifier and single-surah memorization plan (ayah bounds, ISO weekdays,
optional weekly target and algorithm version). These records contain no uploaded photos.
The parent/device language, reading settings, selected child and notification consent stay
device-local. External source records are referenced by IDs only. Restoring a listening cursor offers a
resume action and does not autoplay or credit memorization.

A completed session requires its exact stored, parent-verified recall event: the deterministic
session completion identity, child, single current ayah and completion time must all match.
Completion flags without that evidence are rejected before restoration. Reading a restored
checkpoint never manufactures an attempt or awards new credit.

Input and output are bounded to 16 MiB plus the encryption envelope. Strings, collections,
UTF-8, UUIDs, ownership, supported algorithms, evidence references, journey target coverage,
and canonical ayah references are validated before any write. The generated Room transaction
preserves child relationships and immutable event identities. It does not replace parent rows
with destructive SQLite `REPLACE` operations.

## Snapshot and database compatibility

The additive Room3 migration creates `child_settings` and `memorization_plans`, bringing
the database to 13 tables. It leaves existing child UUIDs, daily quantities and learning
history intact; new tables start empty. Historical compiler-exported schemas1/2 stay
immutable. Schema3 must be the actual compiler export, not a handwritten model.

The portable snapshot decoder accepts versions1/2. Version2 appends the two new record
lists after all legacy fields and preserves legacy record-kind ordinals0–8; the new
kinds are9/10. A v1 import or a missing optional v2 record does not erase newer local
settings/plans. Only an explicit winning record-deletion marker clears one. A permanent
child deletion still blocks all descendants. Equal revision stamps with different
settings/plan payloads reject the complete merge instead of choosing arbitrarily.
Plans are checked against the application's original Quran catalog before restoration.
The QGE1 encryption envelope, KDF and security limits are unchanged.
An older app that accepts only Snapshotv1 cannot read a newly exported v2 payload;
update participating app installations before exchanging the new format. New code
continues to accept the genuine old v1 files.

Immutable synthetic plaintext and encrypted v1 vectors were captured by the **original
Kotlin encoder before production codec edits**, on source `826b30360208184376e3ce875586dac6b25e044f`,
CI38122244452. Their actual JUnit output, artifact digest, decoded hashes and provenance
are recorded in [the legacy capture receipt](LEGACY-FIXTURE-CAPTURE-VERIFICATION-2026-10-11.json)
and [fixture provenance](../core/model/src/test/resources/sync/family-snapshot-v1-provenance.json).
Those vectors must not be regenerated with the new encoder. The successful old-source
capture is separate from verification of the later Room3/Snapshot2 implementation.
Current implementation/acceptance status is recorded in
[the settings/weekly-plan report](CHILD-SETTINGS-WEEKLY-PLAN-IMPLEMENTATION-2026-10-11.md).

## Family boundaries and conflicts

Ordinary restore and synchronization require the same family UUID. Importing an unrelated
family is a separate, explicitly approved action; it preserves child UUIDs and refuses UUID
collisions. On a pristine installation only, an explicitly approved restore can adopt the
original family UUID so another device can join the same family. The new device retains its
own device UUID. A family with children or deletion markers cannot silently adopt another
identity.

Every local owned-data mutation receives a durable Lamport counter, device UUID and update
timestamp. Existing version 1 rows receive revision zero with their existing timestamps;
migration does not create recall evidence. Higher counters from restored snapshots advance
the local clock before subsequent local writes.

Newer progress timestamps take precedence over old backups even when the old backup carries
a higher counter. Ties use revision counter and device UUID. Immutable event-ID collisions
with different evidence abort the merge. Replaying a backup is idempotent; progress counts
are never added together. Incoming credit is conservatively bounded by its own verified
evidence, and timestamps/status/failure counts must be coherent. Concurrent event union does
not automatically award additional due-review credit.

An imported garden unlock must reference the same child's stored attempt and enough
historically credited ayahs for that milestone. Historical assessments use the existing
review rules to validate the claimed reward; they never replace imported progress, add
recall counts or create a new reward. Previously earned unlocks remain valid after later
review failures. Three repeated taps before a due date do not prove three earned credits.
An already-earned unlock can be persisted by a later attempt without that later attempt
receiving recall credit.

A deleted child UUID is permanent: its deletion marker wins against all live copies and
cascades only its owned data. Creating a new profile requires a new UUID. Ordinary record
deletions use timestamp/revision conflict resolution; a newer explicitly started session may
supersede an older session deletion. Incoherent journey evidence or ordering aborts rather
than inventing completed work.

## Optional Supabase account

Email/password authentication belongs to the parent account. The publishable project key is
public client configuration; the app must never contain a service-role or secret API key.
Email confirmation can leave signup without a session, and that state must be displayed
truthfully. Device-bound Android Keystore encryption protects access and refresh tokens.
Passwords and backup passphrases are not stored. Refresh-token rotation must be persisted
before another request uses the new session. Malformed vault records fail without retaining
the underlying exception text or private JSON as an exception cause.

Synchronization is an explicit manual action with cloud consent off by default. It asks for
the backup passphrase each time. HTTPS requests reject redirects and bound all responses.
The encrypted snapshot RPC authorizes the authenticated owner and preserves the immutable
family UUID. Conditional revisions handle concurrent writes: re-fetch and merge on conflict,
up to three attempts, instead of overwriting blindly. The success timestamp is recorded only
after a confirmed write and a final account/consent check.

Signing out revokes the device session and removes this device's encrypted tokens/consent.
It preserves local learning data. Disabling this device's synchronization **does not delete**
the existing remote encrypted backup or another device's local data. Child deletion markers
reach the other device only after both devices synchronize successfully. Offline backups
remain under the parent's control.

Deleting the parent cloud account is a separate permanently confirmed action. The server
requires the authenticated owner, a still-live Auth session and the original stored family
UUID. It removes that parent's Auth account, its Auth sessions and encrypted cloud snapshot.
It preserves local Android learning data, downloaded audio, exported backups and other
devices' offline copies. The Android REST adapter requires a strict successful deletion
response before reporting completion. The static web flow can also delete a parent account
that never uploaded a snapshot. Neither source implementation implies that an account was
deleted or that a public deletion/privacy endpoint has been hosted.

The optional `backend/encrypted-sync` Python endpoint is a separate protocol reference and
is not deployed or used by the normal Supabase account UI. Its five local fixtures execute
the real HTTP parser/handler using bounded in-memory socket IO and real SQLite transactions,
including simultaneous conditional writes and token family isolation. It has no DELETE
endpoint. Hosting that reference requires a proper HTTPS reverse proxy; it binds loopback
only and must never be advertised as an active cloud service merely because the files exist.

## Verification boundaries

Core and Android fixtures cover authenticated encryption, malformed/oversized inputs,
ownership, old-progress protection, immutable evidence, permanent child deletion, pristine
adoption, commit-time authorization expiry and cloud revision conflicts. Supabase activation,
RLS/live-session checks, advisories and actual remote round trips must be recorded separately
after deployment. These source changes do not authorize generating an APK; packaging remains
blocked until the user explicitly asks for it.

The hosted SQL verification is rollback-only. It checks anonymous access on every RPC,
ownership across two parent accounts, direct table access, stale revision writes, and reuse
of the same fixture JWT claims after deleting its previously working Auth session. The
second parent's data remains accessible. Passing this SQL fixture does not establish that
real hosted email confirmation, login, logout or a second Android device has been tested.
Account-deletion fixtures additionally check family confirmation, anonymous/revoked-session
refusal, owned-user/session/snapshot cascade, a no-snapshot account and preservation of the
other parent. All temporary Auth identities and deletion effects roll back.
