# Family challenges pre-implementation audit — 13 October 2026

Starting Git SHA: published `main` is `f18b42ed7ff7a91f89ef74eaa704a371ca73ff6f`. The root agent is separately verifying frozen Phase 5 source `6c0aa79ff0afd4d8a9db8108a847a0937c83a478`, tree `a4de5ed504fd77de2654e8d83adcc681eaf4c915`, on `verify/phase5-activation-2026-10-13`; this component is excluded from that publication.

Git Status: local HEAD remains the historical `58ef36c3294d7324e97e9212d1e427bbb81fc208`; completed source is reconciled against the remote Git tree by the root agent. Do not stage, reset or clean the stale local checkout.

Current Architecture: native Kotlin/Compose, child-scoped Room repositories, encrypted family snapshots, fresh parent PIN guards and immutable learning evidence. Existing verified single-ayah recall and typed connected passage events supply evidence; listening, timer completion and exercise answers cannot establish memorization.

Existing Relevant Features: local child profiles, parent PIN, private encrypted backup/sync and learning evidence. There is currently no challenge domain, private participant permission model or activated family challenge flow.

Existing Tests: core learning/child-isolation tests and native guard/migration tests exist. Their frozen verification is owned by the root agent; this component adds bounded domain and panel-scope tests only.

Known Defects / Requirement Gaps: REQUIREMENTS 55–57 and §22, and MASTER Phase 13 require private family challenges with child-safe identity. Teacher/class management remains a separate extension; it does not defer the family MVP. No public leaderboard or external invitation service exists.

Files Expected To Change: new `FamilyChallenge.kt`, dedicated `FamilyChallengeTest.kt`, new native `FamilyChallengePanel.kt`/`FamilyChallengePanelModelTest.kt`, three dedicated `family_challenge_strings.xml` resource sets and this audit. All component paths contain Challenge/challenge.

Files That Must Not Be Touched: original contracts, existing Room/snapshot/controller/AppState/AppViewModel/shared resources, server SQL, Quran assets, signing files and packaging tasks.

Migration Impact: none in this component. Activation requires the root agent's later additive Room migration, immutable evidence references, scoped deletion/tombstones and a new snapshot schema preserving historical wire formats. This audit does not claim that those integration steps exist.

Security/Privacy Impact: owner parent actions require a freshly checked external parent grant at commit. Invitees are existing child IDs within the same encrypted family. Display only a fresh parent-approved unique alias, rejecting supplied real child names, email/phone/URL-shaped aliases and control characters. Opaque random invitation codes are local-family scope; no message is sent and no cross-account network invitation is claimed. Append-only cancellation and participant exits dominate acceptance so replay/merge cannot rejoin a departed child. Participants can submit their own stored verified evidence only, decline or leave, and never invite or change others. No ages, birthdates, recordings, addresses or real-name display fields are introduced.

Quran Content Impact: references only; no religious wording, content generation, source approval or source modification.

Implementation Plan: bound challenges to 7/14 days and a small verified-evidence target; define owner-scoped setup and consent, immutable invitations/acceptances/exits/contributions, replay-safe merging and friendly private progress without ordered child rankings. Add parent/child panels with callbacks carrying child, family and security epochs. Describe the local private audience and optional participation explicitly.

Acceptance Tests: reject foreign family/owner/child mutation, unauthorised alias and evidence substitution; deduplicate evidence and reject changed payloads; refuse listening/unconfirmed/assisted evidence and events outside membership/window; enforce alias uniqueness and bounded duration/targets; ensure revoke/leave/cancel dominate replay and merge; check private panel scope validation and three-language resource/reference parity. Kotlin execution is the root agent's later source gate; no APK/AAB, live server or installed-device acceptance is claimed here.

## Activation follow-up — 13 October 2026

The additive activation follows the checked Phase 5 source publication. Root approved family-owned storage before shared integration. The new candidate adds Room 6, a family-owned ledger table and Snapshot 5. Historical Room schemas 1–5 and snapshot wire formats 1–4 remain unchanged. Actual compiled pre-challenge version-four vectors were captured from `/tmp/qg-rewards-core-check/classes` before the codec change: empty 180 bytes, SHA-256 `f286f8eb7ce7c694c61254a7e2a737b00ff6bab11884697c90caf8ba76c16a5d`; representative 1,812 bytes, SHA-256 `edc0b4d5e122b5ea7b538fa188c5e4870486bcd19dce6b37c74ebdda4ede0cc4`.

The ledger has no child foreign key. Deleting a participant purges that child's alias, invitation, acceptance and contribution references, preserves the family challenge and other participants, and retains only a deletion UUID. Authoritative child tombstones also reconcile deletion by older clients/direct SQL before backup. A same-family merge preserves terminal actions and deletion; educational-data import from a different family omits its challenges rather than silently transferring social consent. Explicit pristine family identity adoption remains a separate, parent-gated restore.

Private leaderboard scores use actual durable earned-star grants for credited individual-ayah reviews, with one score per `(child, ayah, credited recall ordinal)` slot. Early practice, unsuccessful/unconfirmed recall, listening, timers and exercise answers cannot inflate that score. Verified parent-confirmed connected passage events remain independent passage training evidence and never award individual-ayah mastery. Existing active participation receives contributions inside the actual learning transaction, capped at the agreed goal; manual selection uses the same real evidence. The candidate selects bounded eligible proof and resolves only ledger-referenced history, so unrelated failed attempts cannot make optional sharing block learning.

Every accepted ledger reserves record and byte capacity for withdrawal, cancellation and participant deletion. Automatic sharing catches only a typed capacity condition, holds the proposed contribution and records a local `sharingDeferred` flag while actual learning and earned stars commit. Proof corruption and revoked authorization are not swallowed. A child retains decline/leave controls even when alias privacy makes a shared board unavailable. Child rendering uses scoped projections; the full aggregate is trusted internal repository data. If a later profile rename makes an approved alias reveal a current child name, the shared board is held for parent review rather than silently inventing a replacement alias.

Consent and displayed-goal checks occur inside the repository transaction, in addition to the controller's fresh PIN, immutable command, family/child/epoch and foreground guards. Single-parent authority uses the existing stable family UUID; no new account identity or cross-account invitation service is introduced. Private boards show aliases and capped verified progress, ordered by progress with ties, and expose no public profiles or penalties.

Dedicated source tests cover strict bounded decoding, captured old wire bytes, actual credit proof, replay/merge, privacy tombstones, original compiler-exported Room 5 migration, restart, two local Room stores, transactional rollback, optional sharing capacity and more than 100,000 unrelated failed attempts. These are source verification tests. Native CI, installed-device checks and authenticated two-device cloud acceptance must be recorded separately by the root verification receipt; this draft does not claim them. No packaging, signing, paid resource or live backend mutation occurs in this activation.
