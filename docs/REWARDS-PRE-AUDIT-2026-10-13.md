# Parent rewards pre-implementation audit — 13 October 2026

Recorded before this reward batch's source edits under MASTER-PROMPT §24. Published `main` is `f18b42ed7ff7a91f89ef74eaa704a371ca73ff6f`, tree `26beaf05c30692f89ac4999b2ba3f0390901b306`; the root agent verified the preceding 686-file source baseline with zero differences. A separate, unpublished activation batch is being checked. These new reward paths are deliberately outside that batch's existing owners and must not be presented as activated before persistence and navigation are integrated and verified.

## Current behavior and gap

`ReviewEngine` emits `ReviewResult.creditedRecall` only for a due, hidden, connected, parent-confirmed single-ayah recall. Listening, early repeats, failed or unconfirmed attempts do not earn recall credit. Existing garden thresholds are durable achievements, not a parent reward manager. REQUIREMENTS §12/§14/§51, SPEC-KIT §14, and MASTER Phase9 require meaningful stars, optional family rewards, child isolation and idempotent issuance/redemption. Original contracts remain unchanged.

## Bounded implementation and ownership

Add only `core/model/.../learning/ParentRewards.kt`, its dedicated tests, `app/.../feature/ParentRewardsPanel.kt`, and three dedicated `parent_rewards_strings.xml` resource files. Do not edit Room, migrations, snapshots, sync, AppState, Main UI, Quran content, existing shared resources or packaging tasks. The root agent owns integration and final source evidence.

One star comes from an actual `ReviewResult.creditedRecall` credit slot: child, ayah and the actual resulting successful-recall ordinal. A stable child/event key preserves every immutable source event and prevents replay; two devices crediting the same ayah/ordinal do not earn two stars. No grant is inferred from old progress counts, elapsed time, exercise answers, audio plays or a reconstructed history. Definitions are child-owned, bounded, optional titles for a gift, family time or custom reward. Requests reserve specific earned grants and therefore their credit slots, including different event aliases for the same slot. Immutable parent decision events confirm, cancel or explicitly record delivery; merging never manufactures a delivery event. Overlapping offline spends stay reserved and report `NEEDS_PARENT_REVIEW` until the parent resolves them. Rewards never alter memorization truth.

Panels use resource strings and scoped callbacks carrying the selected child and security epoch. The callback requesting confirmation must enter the application's fresh parent gate; the panel cannot assert a valid PIN or permission. Physical delivery is an explicit parent action, not a result of collecting stars or synchronizing.

## Risks and checks

- Reject foreign-child records, changed immutable event payloads, repeated identities, invalid decision references and unsupported delivery without its approval.
- Check actual credited recall, due-time exclusion, duplicate grants, disjoint merge commutativity, overlapping offline reservation, cancellation, explicit delivery, payload/owner substitution and bounded inputs.
- Keep titles and identifiers out of public surfaces; no child photographs, recordings, financial value, random rewards or punitive balances.
- No current schema/wire change, paid resource, live Supabase change, religious-content approval, APK/AAB, installed-device acceptance or publication claim is made by this source-only component batch.

Persistence must atomically commit a grant with the credited recall, and persist definitions, requests and parent decisions before activation. Backup/sync must preserve the immutable identities and child deletion semantics; the parent gate and security epoch must be rechecked at the final transaction. These are integration requirements, not completed acceptance evidence in this pre-audit.

## Source component checkpoint

The bounded component source and 31 dedicated core cases are prepared. The new adversarial cases cover concurrent credit aliases, unique slot issuance/spending, noncanonical alias reservations, actual ordinal propagation, immutable ordinal substitution, timestamp precision and cast-based mutation attempts after validation. Wallet lists and redemption grant-key sets are defensive, unmodifiable snapshots; callers cannot invalidate cached reservation state through a mutable collection cast. Only the actual-credit factory normalizes its source clock time to milliseconds; imported constructors reject lossy precision. XML parsing, all 33 resource names, exact panel reference coverage and format-placeholder parity pass for default Arabic, Arabic and English.

On 13 October 2026, isolated cached Kotlin2.2.10 compilation targeting JVM17 succeeded, and JUnit4.13.2 executed **31/31 dedicated reward tests successfully** after the immutable-collection hardening. The isolated run compiled the actual ChildId, AyahKey, AyahProgress, ReviewEngine, ParentRewards and ParentRewardsTest sources into `/tmp`, without Gradle or network. Its local receipt includes SHA-256 hashes of all six input files. A separate read-only reviewer found no remaining standalone slot-accounting or reservation blocker. This proves the bounded domain component, not Compose compilation, Room/schema/backup/UI integration, installed-device behavior or complete G06 acceptance. No packaging, Gradle, network, Room/snapshot/shared UI mutation or external publication was performed by this component owner.
