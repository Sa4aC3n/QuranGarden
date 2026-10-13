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
