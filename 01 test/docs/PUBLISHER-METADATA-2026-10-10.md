# Publisher metadata and release preparation — 10 October 2026

The project owner supplied the following exact public values for QuranGarden. They are now present in the Arabic/English privacy source and account-deletion footer.

| Release field | Supplied value | Evidence and scope |
| --- | --- | --- |
| Public developer / publisher display name | `ajilika technologies` | Explicit user reply on 10 October 2026; preserve this spelling and lowercase form. |
| Public support / privacy email | `ajilika.tec@gmail.com` | Explicit user reply on 10 October 2026; visible text and `mailto:` target use the same address. |
| Account-deletion source | `backend/supabase/web/index.html` | Parent-only Auth/deletion source; no public hosted URL has been configured or tested. |
| Privacy source | `backend/supabase/web/privacy.html` | Bilingual draft now covers the Android app and account-deletion website; final review/public hosting remain pending. |
| Policy effective date | Not assigned | The source update date is not a policy approval or publication date. |
| Public display authorization | Supplied by the project owner | The developer/contact fields are complete for source display; no independent corporate-verification requirement is introduced. No registration or address is invented. |
| Support / recovery behavior | Public contact displayed | The page opens the user's email client; no email was sent by this work and no automatic account-recovery flow is claimed. |
| Page hosting and provider retention | Pending verification | No invented public URL, processing locations, retention periods, or complete-infrastructure erasure promise. |

## Source change

The privacy page replaces the outdated “not supplied” publisher/contact placeholders with the actual name/email in both languages. It retains explicit draft labeling and unresolved retention/hosting/effective-date requirements. The deletion page adds bilingual developer/support footer labels; the Latin name and email have explicit left-to-right language markup. Existing Auth, confirmation, family UUID checks, session clearing and deletion scope are unchanged.

The contact link is exactly `mailto:ajilika.tec@gmail.com`, without subject, body, family metadata, or credentials. Selecting it opens the user's email client; these source files send no support email themselves. The contact link does not implement automated account recovery; the owner-supplied name/email are sufficient for these public display fields.

## Release tasks still required

- Use the owner-supplied developer name/email consistently in store and public release fields. The source display fields are complete; this is not contingent on independent corporate verification.
- Provide and exercise a parent account-access recovery path or a working support procedure.
- Review the completed whole-app/site draft against actual production settings. The source draft now covers local child learning data, optional encrypted sync, audio, device reminders and exported backups; see `APP-PRIVACY-DRAFT-2026-10-10.md` for its source-evidence review. Public hosting and provider-retention details remain pending.
- Verify and disclose actual sync/page-host provider processing locations, request/security logs, infrastructure-backup retention and any legal exceptions. Set an effective date only when a policy is reviewed and published.
- Host the finalized privacy/deletion pages on an HTTPS service that satisfies the strict USD 0 monthly budget, set the documented response headers, and verify their real URLs and deletion flows before any Play Console submission.

No public hosting, final policy approval, store submission, signing operation, release package, or account recovery completion is implied by this metadata record. The user's instruction to avoid APK/AAB generation remains in force.

## Verification of the initial publisher metadata change

Executed after the initial metadata source edits on 10 October 2026:

- `node backend/supabase/web/tests/account-client.test.mjs`: **15 passed; 0 failed, cancelled, skipped or TODO**. These are existing local security/contract cases with synthetic responses; they make no live Auth or deletion request.
- Focused HTML/text inspection: **passed** exact name/email consistency in both privacy languages and the deletion footer; all three contact links are plain `mailto:ajilika.tec@gmail.com`; existing CSP/meta values, scripts and form IDs are unchanged; the index diff is confined to the footer; privacy remains script-free, no-index and explicitly a draft. The documentation link resolves, and UTF-8/final-newline/whitespace/literal-control checks passed.
- Precise before/after diffs of the three owned existing files were inspected. No JavaScript client, config, Android file, SQL, workflow or original contract was edited by this phase.

The six synthetic browser checks were **not executed** for this metadata phase. Actual hosted deletion, browser/device behavior, mailbox ownership and account recovery remain separate acceptance work. No new APK/AAB, hosting deployment, email or Supabase mutation was performed.

## Whole-app privacy extension

A subsequent, separately pre-audited phase on 10 October expanded `privacy.html` to cover the Android app and account-deletion site while preserving the supplied name/contact and existing website session/deletion statements. This closes the missing whole-app draft scope; it does not approve the policy or supply unknown provider retention/hosting details. The whole-app source/privacy review and its focused verification are recorded in `APP-PRIVACY-DRAFT-2026-10-10.md` and `APP-PRIVACY-PRE-AUDIT-2026-10-10.md`. The earlier 15 Node results above remain historical metadata-phase checks, not a fresh run or deployed/privacy acceptance result.
