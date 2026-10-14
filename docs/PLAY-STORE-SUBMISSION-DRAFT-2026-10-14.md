# Google Play submission draft — 14 October 2026

Status: **prepared source drafts, not submitted and not production approved**. The current goal is the already selected internal testing track. No new APK/AAB is authorized by this document. The signed 12 October AAB predates the 14 October features and cannot demonstrate their installation.

**Later14 October acceptance update:** [privacy](https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/privacy) and [deletion requests](https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/delete-account) are now deployed as public UTF-8 text on the existing Supabase Free project. Five real unauthenticated HTTP checks passed, including exact bytes and security headers; [receipt](../backend/supabase/public-pages/live-verification-2026-10-14.json). The deletion pathway is a support email request with ownership verification, not the retained unpublished browser sign-in UI. These verified URLs are prepared for Console entry, not yet submitted there. Original supplied content approval is now recorded from the owner's explicit report of specialist review in [the content receipt](CONTENT-ACCEPTANCE-2026-10-14.md); the separate365-card library remains unfinished. These updates supersede the corresponding pending statements in the original working table below.

## Identity and listing

Package: `com.ajilika.qurangarden`. Publisher: **ajilika technologies**. Public support: **ajilika.tec@gmail.com**. Category candidate: Education; the owner confirms it in Console. Arabic is the configured default locale. Copy-ready drafts are in [publishing/listing](../publishing/listing/README.md); the English store title omits the colon to fit the30-character limit. The in-app English name remains unchanged.

The [existing app page](https://play.google.com/console/u/0/developers/6839550047456072292/app/4975960681615790394) and internal release URL are recorded in [google-play.json](../publishing/google-play.json). This is not proof of upload, rollout or a tester installation. The available environment has no authenticated Google Play publishing connection.

## Owner declarations to complete from real evidence

| Console item | Prepared position and remaining decision |
| --- | --- |
| Ads | Source contains no ad integration; declare against the final packaged dependency inventory. |
| Target audience / Families | The product intentionally includes children from age4. Do not select adult-only to avoid Families requirements. Select the actually supported Console age groups after checking content and UX suitability. A parent account does not alone establish an adult target audience. |
| Content rating | Complete the real IARC questionnaire. Do not invent an approved rating. Private same-family challenges and aliases must be described accurately where asked; no public chat or public leaderboard is implemented. |
| App access | Offline learning needs no child account. Parent controls require a locally created PIN. Optional cloud features require a parent account; supply a dedicated working reviewer account through Console if reviewers need those features. No PIN/password/test credentials belong in GitHub or these drafts. |
| Privacy policy | The bilingual HTML source exists in `backend/supabase/web/privacy.html`; **no verified public URL yet**. Publish, check unauthenticated access, and link it both in Console and in the app before closing this item. An expected Site URL or owner-private page is insufficient. |
| Account deletion URL | Parent sign-in and deletion source exists in `backend/supabase/web/index.html`; the public URL and authenticated deletion still need real acceptance. Deletion of cloud data does not automatically erase other devices or exported backups. |
| Foreground services | Manifest declares media playback foreground service and wake lock. If Console requests the declaration/demo, explain explicitly started companion/bedtime listening, bounded timer and stop notification. Record a video from the real installed candidate; do not claim a source-only demonstration. |
| Distribution rights | Publisher/license evidence is present; project human review remains pending. Do not claim religious certification or a365-card approved child library. |

## Data Safety working inventory — not a submitted answer

Google defines these answers by actual collection/transfer and policy exceptions, including service providers and encryption; an encrypted blob does not justify automatically answering that no data leaves the device. The owner must verify the final SDKs, providers and practices before attesting.

| Actual data flow | Candidate classification / decision to verify |
| --- | --- |
| Optional Supabase parent Auth | Parent email and account identifier for account management and authentication; optional to offline learning. Review provider retention/logging and required form categories. |
| Optional encrypted family synchronization | Family/child identifiers, aliases, age bands, plans, learning activity, reader choices and challenge ledger travel in the encrypted snapshot. Review personal-info/app-activity categories and whether the applicable end-to-end encryption exception is actually satisfied. Do not infer the exception solely from client encryption. |
| Audio stream/download | Recitation provider receives network address and requested audio URL. Determine applicable collection/retention categories with provider evidence; no child alias is sent in that request. No location permission or derived location feature is implemented. |
| Device-only state / exported backup | Local learning data remains local unless a parent syncs or exports. An export destination selected by the parent is outside app control. Distinguish device-only data from cloud transfer. |
| Permissions and identifiers | Manifest has no microphone, camera, location or advertising-ID permission. It includes Internet/network, optional notifications, boot reminder scheduling, foreground media playback and wake lock. The app does not record or automatically grade child speech. |
| Deletion / transport | HTTPS and authenticated deletion are implemented in source. Verify real transport, live deletion and provider retention before final declaration; distinguish account deletion from local files and exported copies. |

Google currently exempts apps distributed **exclusively through internal testing** from the Data Safety form. That exemption does not remove other applicable policies or justify incorrect statements when moving to another track. [Official Data Safety guidance](https://support.google.com/googleplay/android-developer/answer/10787469), checked14 October2026.

## Assets and acceptance still needed

- Store icon512×512 and feature graphic1024×500 with owned artwork; source launcher artwork is not proof of a completed store export. Prepare only the required formats after checking the final image specifications.
- At least two real phone screenshots from the actual candidate. Show learning, review, garden and parent features without real child details. Do not render screenshots as evidence that the app was installed.
- Confirm final AAB package/version/signature and release notes after an explicit package request. Confirm Console acceptance, tester opt-in link and a Play-installed candidate separately.
- Close human-content, live Auth/two-device and actual accessibility/audio/device acceptance gates before claiming production readiness. See the [two-day plan](TWO-DAY-EXECUTION-PLAN-2026-10-14.md).

For personal developer accounts created after13 November2023, Google currently requires at least12 continuously opted-in closed testers for14days before applying for production access. Account type/date and existing production access are unverified here; **do not assume the requirement applies or has been met**. Internal testing remains the selected initial track. The two-day target cannot guarantee a public release. [Official testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465), checked14 October2026.

Other checked official references: [preview asset specifications](https://support.google.com/googleplay/android-developer/answer/9866151) and [foreground-service requirements](https://support.google.com/googleplay/android-developer/answer/13392821). These drafts and policy checks do not change Console settings, invite testers or send messages.
