# Google Play submission draft — 14 October 2026

Status: **prepared source drafts, not submitted and not production approved**. The current goal is the already selected internal testing track. No new APK/AAB is authorized by this document. The signed 12 October AAB predates the 14 October features and cannot demonstrate their installation.

**Current acceptance update — 15 October:** The owner explicitly requested a new debug APK for phone testing; that request authorizes this test APK without asking again, but no current APK has been delivered. It does not authorize a new AAB or public release. The owner currently has one Android phone; actual two-device synchronization remains `NOT_RUN`.

The [privacy policy](https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/privacy) and [deletion-request instructions](https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/delete-account) are deployed as public UTF-8 text on the existing Supabase Free project. Five real unauthenticated HTTP checks passed, including exact bytes and security headers; [receipt](../backend/supabase/public-pages/live-verification-2026-10-14.json). The deletion pathway is a support email request with ownership verification, not public self-service deletion or the retained unpublished browser sign-in UI. These verified URLs are prepared for Console entry, not yet submitted there.

The owner's report of specialist approval is accepted for four original datasets and 462 payload hashes; [content receipt](CONTENT-ACCEPTANCE-2026-10-14.md). The annual library now provides 365 parent-guided original-source readings; age-adapted editorial explanations, vocabulary and lessons remain separate. App source `d45956fe20cb4c0eaa56b090203bcd7f4d02ed89` passed [CI38613162607](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38613162607), with 1033 JVM cases and 205 distinct Python cases; [annual implementation](ANNUAL-SOURCE-LIBRARY-2026-10-14.md) and [verification receipt](ANNUAL-SOURCE-LIBRARY-VERIFICATION-2026-10-15.json). This does not establish a result for later Phase 14 changes, installed-device tests, or Play acceptance.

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
| Privacy policy | The [public bilingual policy](https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/privacy) is deployed as `text/plain; charset=utf-8`, passed the recorded unauthenticated HTTP checks, and is linked in app source. Enter the verified URL in Console; actual Console acceptance remains unconfirmed. The retained HTML draft is not the published endpoint. |
| Account deletion URL | The [public support-request instructions](https://xdcizsngjmdcqnajsdwk.supabase.co/functions/v1/qg-public-pages/delete-account) are deployed and linked in app source. Support must verify account ownership before deletion; the page does not perform self-service deletion. Direct authenticated deletion exists in the app but still needs live acceptance. Cloud deletion does not automatically erase device data or exported backups. |
| Foreground services | Manifest declares media playback foreground service and wake lock. If Console requests the declaration/demo, explain explicitly started companion/bedtime listening, bounded timer and stop notification. Record a video from the real installed candidate; do not claim a source-only demonstration. |
| Distribution rights | Publisher/license evidence is present and the owner's report of specialist approval is accepted for the four original datasets/462 payloads. The active annual library contains 365 parent-guided original-source readings; it is not 365 age-adapted editorial explanations. Do not claim religious certification or approval of a newly written child library. |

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
- Deliver and identify the already authorized debug APK for the owner's one-phone checks. A new AAB still needs its own explicit request; confirm its package/version/signature and release notes separately. Confirm Console acceptance, tester opt-in link and a Play-installed candidate independently.
- Close the remaining child-editorial content, live Auth/two-device and actual accessibility/audio/device acceptance gates before claiming production readiness. Existing original-source approval must not be requested again. See the [two-day plan](TWO-DAY-EXECUTION-PLAN-2026-10-14.md).
- Automated `FunctionalFlowTest` setup is destructive. The new source guard requires `qgAllowDestructiveFixture=true`; use that opt-in only on a disposable debug installation in an emulator, never on the owner's real phone or family data. Its implementation is not evidence that instrumentation or the new Phase 14 checks passed.

For personal developer accounts created after13 November2023, Google currently requires at least12 continuously opted-in closed testers for14days before applying for production access. Account type/date and existing production access are unverified here; **do not assume the requirement applies or has been met**. Internal testing remains the selected initial track. The two-day target cannot guarantee a public release. [Official testing requirements](https://support.google.com/googleplay/android-developer/answer/14151465), checked14 October2026.

Other checked official references: [preview asset specifications](https://support.google.com/googleplay/android-developer/answer/9866151) and [foreground-service requirements](https://support.google.com/googleplay/android-developer/answer/13392821). These drafts and policy checks do not change Console settings, invite testers or send messages.
