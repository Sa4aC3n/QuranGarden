# Whole-app privacy draft — pre-implementation audit

Recorded **before privacy HTML edits on 10 October 2026**, under MASTER-PROMPT §24. This phase extends the existing bilingual draft to the actual Android app and its account-deletion website. The user supplied the public developer name `ajilika technologies` and contact `ajilika.tec@gmail.com`; those authorized display values are sufficient for this source work.

Starting Git SHA: root-reported published source `5ac18decf5fe047e92b4c406383b3c5cd57ab73f`, with native no-packaging run `38070161559` in progress at assignment. Local HEAD remains historical `58ef36c3294d7324e97e9212d1e427bbb81fc208` because publication uses the GitHub Git Data API. The root agent owns source-CI and remote publication evidence; this privacy phase makes no new native/deployed acceptance claim.

Git Status: owned privacy/README are locally modified; publisher metadata is locally untracked but belongs to already-published work. Numerous other implementation/evidence paths also differ from historical local HEAD. Preserve them; do not reset, clean, stage broadly, or publish from this agent. Copies of the three owned existing files and SHA-256 baselines for the contracts and relevant immutable production source were saved outside the repository before edits.

Current Architecture: local Room v2 stores family learning records in ordinary private app storage, without an added database-encryption provider. Non-secret UI/audio preferences use DataStore. Parent PIN verifier/throttle metadata and native Supabase session credentials use AES-GCM vaults with device-bound Android Keystore keys. Optional parent-authorized/manual sync uploads client-encrypted family snapshots; a separate script-free bilingual privacy page accompanies the static account-deletion client.

Existing Relevant Features: child alias/age band/daily quantity; learning/review/session/recall/garden records; daily journeys/habit labels/clocks/companion state; explicit audio downloads and user-requested streaming; optional device-local generic reminders; encrypted file export/import and family synchronization; local child deletion with permanent deletion tracking; separately confirmed active cloud-account deletion; transient browser Auth/deletion flow. Android automatic app backup/transfer is disabled by manifest/extraction rules. These source behaviors were read before drafting.

Existing Tests: native/source verification belongs to the root's existing CI. The earlier metadata phase passed all 15 existing Node account-client cases. Those mocked client results do not establish hosted deletion, provider retention, mailbox operations or app privacy acceptance. This documentation/HTML phase changes no client behavior and will use focused source-evidence and HTML checks; no duplicate mirror tests or new native CI is planned.

Known Defects: the current privacy draft covers the account-deletion website alone and omits Android local learning data, ordinary database storage, optional encrypted sync metadata, file exports, recitation network connections, device reminders and the distinctions between child deletion, cloud-account deletion and other copies. Some publisher documentation still treats the supplied public name/email as insufficient pending independent corporate verification; that demand is unnecessary for displaying the authorized metadata.

Requirement Gaps: REQUIREMENTS §22 and SPEC-KIT §29 require data minimization, pseudonyms, explanation of local versus optional synced data, and clear child/account deletion scope. The privacy draft must describe actual implemented features and user choices, rather than future avatar/photo/social/recording features or unverified provider retention. A final reviewed, publicly hosted policy and real deletion URLs remain release acceptance work.

Files Expected To Change: `backend/supabase/web/privacy.html`; `backend/supabase/web/README.md`; `docs/PUBLISHER-METADATA-2026-10-10.md`; new `docs/APP-PRIVACY-DRAFT-2026-10-10.md`; this audit.

Files That Must Not Be Touched: original `REQUIREMENTS.md`, `SPEC-KIT.md`, `MASTER-PROMPT.md`; deletion-page `index.html` footer already completed; JavaScript/CSS/public config; Android Kotlin/Java/resources/assets; Gradle/dependencies; SQL/migrations/RPCs; workflows; other agents' docs/CI receipts; passwords/tokens/signing or generated packages.

Migration Impact: none. Room, encrypted envelope, family snapshot, database policies, RPCs and application settings are unchanged. No data is imported, erased, synchronized or rewritten by drafting this page.

Security/Privacy Impact: accurately separate app-private ordinary learning storage from encrypted PIN/session vaults and encrypted portable/cloud family backups. State that passwords go to parent Auth over HTTPS, the independent backup passphrase is not uploaded, and family ownership/revision metadata remains visible to the sync provider. Disclose recitation providers' connection IP/request information without claiming their logs or retention settings. Preserve script-free/no-index/CSP/referrer settings and existing accurate website transient-session statements. The supplied developer/email stay visible without imposing independent corporate verification. Do not send email, create Auth accounts, mutate services, invent laws/rights/retention durations or imply policy approval.

Quran Content Impact: none. Bundled scripture/meanings/provenance/timing sources and religious-content approval remain unchanged. The privacy draft describes offline content and external recitation connections only.

Implementation Plan:

1. Produce matched Arabic/English sections covering local learning/preferences, parent access, optional Auth/manual encrypted sync, export/import, audio connections, device reminders, permissions/no tracking, deletion/retention and the website's existing behavior.
2. Explain permanent deletion identifiers/revision metadata, next manual sync propagation, unchanged old exports/cloud copies until an explicit action, and independent local-device/audio deletion. Do not promise instant erasure of every infrastructure copy.
3. Keep explicit draft status, unresolved provider retention/logs/processing/hosting and effective date. Use the authorized name/contact; do not invent registration, jurisdiction, recovery features or hosted URLs.
4. Update website activation/readme and publisher record to reflect the broader draft; write a reviewable data-flow/source-evidence record.
5. Check bilingual semantic coverage, HTML structure/link/CSP/script hygiene, exact publisher metadata and actual source markers. Compare immutable source hashes and owned-file diffs. Freeze for root integration; no new app package, client test repetition, site deployment or service mutation.

Acceptance Tests:

- Both languages cover the same actual app/site scope, data purposes, user choices and deletion distinctions, using exactly `ajilika technologies` and `ajilika.tec@gmail.com`.
- No claim that ordinary Room learning data is encrypted; actual Keystore vaults and passphrase-encrypted snapshots are described separately. No child account, raw recording, photo/location permission, automatic backup, ads or analytics is invented.
- Audio wording reflects actual playback: prefer verified local files and stream a requested recording when no usable local file exists or local playback fails; parent approval applies to retained downloads, not a fictitious universal streaming-consent gate.
- File-picker exports, local child deletion/deletion tracking, manual sync, cloud-account deletion, other devices/audio/old files and provider infrastructure retention remain distinguishable.
- Existing privacy CSP/meta settings and absence of scripts remain unchanged. Plain support mailto links carry no family/credential/query data; page remains explicitly a draft with no assigned policy-effective date or hosted URL.
- Relevant source/contract/config/index hashes remain unchanged; only the five authorized paths change. Focused source/static checks are recorded separately from unexecuted browser/device/deployed/retention acceptance.

Verification status at audit time: the source review and pre-edit baselines are complete; broader privacy HTML/documentation edits and their verification have not started.

## Implementation and verification outcome

Recorded after the prior audit: `privacy.html` now has matched Arabic/English coverage of the actual app and account-deletion website, with 11 topics per language. It distinguishes ordinary app-private learning storage, Keystore-protected PIN verifier/session vaults, optional parent Auth/manual passphrase-encrypted sync and exports, requested audio streaming/parent downloads, per-device generic reminders, retained deletion identifiers, active cloud-account deletion and other copies. The supplied developer/contact fields are complete for display without an independent corporate-verification demand. Provider retention/log/processing/hosting details and effective publication remain unresolved; the page is still explicitly a draft.

**30 focused static/source-evidence checks passed.** Existing privacy CSP/meta/referrer/no-index settings and script-free behavior are unchanged; eight accurate prior website/session/deletion/retention paragraphs are preserved verbatim. Of 96 immutable-source baselines, 95 remained unchanged; the one concurrent root-owned `AppScreen.kt` plural-resource repair was identified and explicitly confirmed by the root, rather than concealed as a privacy-phase edit. No original contract, storage/crypto/Auth/SQL/config/client/index change was made by this agent.

The previous 15 Node client results remain historical; client behavior is unchanged and those tests were not repeated. No new tests/CI, device/browser run, Auth/account request, email, service mutation/deployment, APK/AAB or store submission occurred. The five authorized paths are frozen for root publication. See `APP-PRIVACY-DRAFT-2026-10-10.md` for the full data-flow/source review and actual acceptance limitations.
