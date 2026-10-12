# Parent account deletion website

This static Arabic/English page lets a parent sign in and request permanent deletion of their Supabase account, live Auth sessions and owned encrypted cloud family backup. It uses only the parent's Auth access token and a modern public `sb_publishable_...` application key. It does not create accounts, read/decrypt child backups, persist credentials, or need the Android app. No page hosting or hosted deletion verification is claimed by these source files.

## Activation

1. Provision and verify the explicitly selected Supabase project using `../schema.sql` and `../verification.sql`. Both `public.qg_remote_family()` and `public.qg_delete_parent_account(p_family_id uuid)` must be deployed. The deletion RPC must require a still-live permanent parent Auth session, atomically compare the owned original family UUID, delete the account/sessions/owned backup, and return exactly a Boolean `deleted: true`. A `null` family argument is allowed only when that parent has no uploaded family backup.
2. The source now contains the verified project configuration, matching Android. For a different verified project, replace both values in `public-config.mjs` together: an HTTPS project origin such as `https://PROJECT.supabase.co`, and a modern `sb_publishable_...` key. Only a single `*.supabase.co` project hostname, no path/query/fragment/credentials, and the publishable key prefix are accepted. Secret/service-role keys and legacy JWT keys are refused. Leave values empty for unconfigured deployments; the page then disables credential inputs and sends no API requests. This project configuration was added on 10 October; actual page hosting remains pending.
3. The user supplied the public developer name **ajilika technologies** and support email **ajilika.tec@gmail.com** on 10 October 2026; both are displayed in the deletion-page footer and both privacy languages. `privacy.html` now describes the actual Android app and this website: local child learning data, separate encrypted PIN/session vaults, optional parent Auth/manual encrypted sync, file export/restore, recitation connections, device reminders and deletion scope. The supplied name/contact are sufficient for these public fields. Complete and review the actual hosting providers, processing locations, provider-log/infrastructure-backup retention, applicable exceptions and effective date before publication. The file remains a draft and must not be presented as a finalized policy. See [`docs/APP-PRIVACY-DRAFT-2026-10-10.md`](../../../docs/APP-PRIVACY-DRAFT-2026-10-10.md) for the source/data-flow review and [`docs/PUBLISHER-METADATA-2026-10-10.md`](../../../docs/PUBLISHER-METADATA-2026-10-10.md) for release metadata.
4. Publish the production static files (`index.html`, `styles.css`, `app.mjs`, `account-client.mjs`, `public-config.mjs`, and the finalized `privacy.html`) on an HTTPS static host. Keep tests and source documentation out of the public deployment. Serve `.mjs` as JavaScript. No SDK installation, secrets, server-side environment variables or build step are needed. Public values in `public-config.mjs` are meant to be readable.
5. Set response headers on **both** HTML pages and the static host: `Content-Security-Policy` matching the page policy with `frame-ancestors 'none'` added; `X-Frame-Options: DENY`; `Referrer-Policy: no-referrer`; `X-Content-Type-Options: nosniff`; `Cache-Control: no-store`; `Permissions-Policy: camera=(), microphone=(), geolocation=()`. Enable HSTS on a fully HTTPS hostname when appropriate. The HTML CSP is a fallback; `frame-ancestors` requires a response header. Do not inject analytics, third-party scripts, credential logging or authentication cookies into this page. Configure and disclose the host's own request/security logs.
6. Use the real HTTPS deletion-page URL in the Play Console account-deletion field. Test with expendable parent accounts: owned-family deletion; no-backup account deletion; wrong family rejection; anonymous/stale-session denial; another account's backup survival; and inability to sign in again after successful deletion. Confirm that local Android records, downloaded audio and exported files remain until explicitly erased locally. Record hosted results separately from the mocked source checks.

If the project enforces Auth CAPTCHA or multi-factor challenges, this password-only page deliberately does not bypass them. Sign-in will fail closed until the page adds that challenge flow and it is verified. Account recovery is not implemented in this page or the current Android client. The supplied public support address is displayed; no automatic recovery flow is implied by this contact field. Exercise the intended support/recovery procedure as part of release acceptance. A `mailto:` link only opens the parent's email client when selected; the page does not automatically send email or create a recovery request. This page does not invent a recovery URL or direct parents to an unavailable app feature.

## Confirmation and privacy behavior

The parent sees their Auth email and cloud family UUID after login, then types `حذف` (Arabic) or `DELETE` (English), types the whole family UUID when one exists, and acknowledges the cloud/local deletion scope. The page rereads owned metadata immediately before calling deletion, and sends the original verified UUID rather than trusting arbitrary form input. Accounts without a cloud backup require the same typed intent and scope acknowledgment, followed by a second no-backup check and a `null` family argument. The backend's atomic authorization remains the security boundary.

The password field is cleared as soon as sign-in starts. No refresh tokens are kept, no credentials are put in cookies/browser storage/URLs/logs, and Auth requests omit cookies. The access session lives only in a JavaScript closure; the UI cannot read its token. Fields/session are cleared on errors, sign-out, expiry, `visibilitychange` when hidden, `pagehide`, and a restored back/forward-cache page. Browser password managers and developer network tools operate independently; JavaScript cannot guarantee erasure of immutable strings from browser process memory. Ordinary sign-out revokes only this page's Auth session. Hiding the page attempts local server logout with `keepalive`, without claiming that this request always succeeds.

The page requires a strict `deleted: true` service response before claiming deletion. If a deletion request's result is lost or invalid, it says the outcome is unknown and does not automatically retry. This includes closing/hiding the page during deletion: aborting the browser request cannot undo a server operation that already ran.

Account deletion removes the active cloud/auth records. Retained infrastructure backups or security logs are subject to the verified provider/publisher retention policy; neither this template nor the UI promises immediate erasure of all infrastructure copies.

## Local verification

From the repository root:

```sh
node backend/supabase/web/tests/account-client.test.mjs
node backend/supabase/web/tests/browser-check.mjs
```

The first command runs 15 Node security/contract tests without dependencies or network. Running `node --test` in some managed runners reports the file as one aggregate test; direct execution prints the individual cases. The browser command requires an existing `playwright` installation and Chromium (default `/usr/bin/chromium`, override with `QG_CHROMIUM_PATH`). It fulfills every request from local files or synthetic responses through Playwright interception, without starting a listener, and runs six mocked mobile-browser checks. It never contacts Supabase or deletes an account. It saves screenshots under `/tmp/qg-account-deletion-web`, outside the repository. No Android package is generated.

For a manual local preview, serve this directory from a local HTTP server and open `index.html`. Keep public configuration empty unless using a verified project. A `file://` preview will not run the module imports correctly. Production must use HTTPS.

## Official API references checked on 2026-10-07

- [Supabase changelog](https://supabase.com/changelog) (the `.md` endpoint was requested but the web reader rejected its content type).
- [Auth OpenAPI: password grant and scoped logout](https://github.com/supabase/auth/blob/master/openapi.yaml).
- [Password sign-in](https://supabase.com/docs/reference/javascript/auth-signinwithpassword).
- [Sign-out and access-token limitations](https://supabase.com/docs/guides/auth/signout).
- [Public application keys](https://supabase.com/docs/guides/getting-started/api-keys).

Hosted activation, actual deletion/session revocation, privacy finalization and Play Console URL submission remain deployment checks, not claimed source-test results.
