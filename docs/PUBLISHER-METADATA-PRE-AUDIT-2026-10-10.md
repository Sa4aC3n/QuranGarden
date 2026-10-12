# Publisher metadata — pre-implementation audit

Recorded on **10 October 2026 before editing the public pages**, under MASTER-PROMPT §24. The user supplied the exact public developer name `ajilika technologies` and support address `ajilika.tec@gmail.com` for display and release information.

Starting Git SHA: published `main` is `0753e958138a29ecf0a82f896e50453fa90f1077`. Local HEAD remains historical `58ef36c3294d7324e97e9212d1e427bbb81fc208` because source publication uses the GitHub Git Data API. Native source CI `38068487968` is being independently verified by the root agent; public Supabase HTTP run `38068488089` passed its six anonymous checks. This phase does not reinterpret those as an authenticated deletion or release acceptance test.

Git Status: the web README has local tracked changes from already-published source; index/privacy files are in the locally untracked web directory. Numerous other locally modified/untracked source and evidence files belong to the existing implementation. Preserve them without reset, clean, broad staging, or publication from this agent.

Current Architecture: the account-deletion site is dependency-free static HTML/CSS/ES modules. A permanent parent's transient Supabase Auth session authorizes family metadata/deletion RPCs. The separate privacy page is bilingual, has no JavaScript, and explicitly remains a draft. No public page host is configured or verified.

Existing Relevant Features: account deletion requires typed intent, original owned family UUID where present, scope acknowledgment, and a fresh family metadata read. The footer links to the privacy draft. That draft explains active-record deletion, device/export exclusions, transient credentials, and unresolved infrastructure retention.

Existing Tests: the existing account-client suite has 15 Node security/contract cases. Six synthetic browser checks exist but require Playwright and Chromium; no browser execution is promised by this metadata phase. No native, schema, HTTP, or deployment behavior changes are planned.

Known Defects: the privacy source still says no publisher/contact were supplied although the user has now supplied both. The deletion-page footer does not display them, and release preparation has no dedicated record of the authorized spelling/contact.

Requirement Gaps: fill the concrete supplied public metadata consistently in Arabic/English source and a reviewable release record. Public metadata does not establish a legal registration, independently verified mailbox ownership or recovery process, hosted URL, approved final policy, effective date, or provider-retention duration.

Files Expected To Change: `backend/supabase/web/privacy.html`; only the publisher/contact footer markup of `backend/supabase/web/index.html`; `backend/supabase/web/README.md`; new `docs/PUBLISHER-METADATA-2026-10-10.md`; this audit.

Files That Must Not Be Touched: original `REQUIREMENTS.md`, `SPEC-KIT.md`, `MASTER-PROMPT.md`; Android Kotlin/resources; Quran/meaning/audio assets; Supabase configuration, client JavaScript, schema/migration/verification SQL, workflows; other agents' evidence/docs; credentials; packaging/signing artifacts.

Migration Impact: none. No database, Room, RPC, snapshot, key, or deployment setting changes.

Security/Privacy Impact: the user authorized this name/email for public display. Use an ordinary `mailto:` link with no prefilled family or credential data. Do not send email, verify ownership by an unsolicited message, create Auth accounts, or claim automated recovery. Keep existing CSP, no-referrer, script-free privacy page and transient credential behavior unchanged. Do not invent retention or legal facts.

Quran Content Impact: none. No scripture, meanings, religious approvals, or audio content changes.

Implementation Plan:

1. Replace missing-metadata claims with the exact developer name and public support email in both languages, using explicit direction/language markup for Latin text in Arabic prose.
2. Add those same visible values in the deletion-page footer without modifying JavaScript translation/auth/deletion behavior.
3. Update activation instructions and write a release metadata record distinguishing supplied values from outstanding verified legal/hosting/retention/recovery details.
4. Inspect the precise owned-file diff and HTML/text consistency; run the existing 15 local Node client cases. Report results separately from unexecuted browser/device/deployment acceptance.
5. Freeze the checked files for root integration and `main` publication. Do not package Android, publish a site, send emails, or mutate Supabase.

Acceptance Tests:

- Both privacy languages and the deletion footer display `ajilika technologies` and `ajilika.tec@gmail.com` exactly; links target only `mailto:ajilika.tec@gmail.com` with no query data.
- Old assertions that the developer/support metadata was not supplied are removed; unresolved legal details, verified contact/recovery, hosting, provider retention and effective publication remain explicit.
- Privacy retains its draft status, no JavaScript, no-index directive and existing CSP. The deletion page's only source delta is the footer.
- Existing 15 Node security/contract cases pass without network or a real account. Source-only checks are not presented as hosted deletion, contact ownership, device tests, or production approval.
- No application package, email, API mutation, migration, credential/config change or unrelated file edit occurs.

Verification status at audit time: implementation and local verification of this metadata change have not begun.

## Implementation and verification outcome

Recorded after the audit and source edits: the exact supplied developer name and support address now appear in both privacy languages and the deletion footer. The new release metadata record distinguishes those supplied values from unverified legal identity, mailbox/recovery, provider retention, hosting, policy approval and effective date. Privacy remains a draft; no public host or full-app policy is claimed.

The existing Node account-client command passed **15/15 cases** with no failed, cancelled, skipped or TODO cases. Focused static HTML/text checks passed exact metadata/mailto consistency, unchanged CSP/meta/script/form identifiers, footer-only index changes, draft privacy status and text/document-link hygiene. Owned-file diffs were inspected. Browser, device, authenticated deletion and mailbox verification were not run; no Android package, email, API mutation, config, SQL or workflow change was made. See `PUBLISHER-METADATA-2026-10-10.md` for the actual verification record.

This agent's five owned files are frozen for root integration. Root publication remains separate from these local results.
