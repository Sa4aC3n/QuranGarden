# Supabase encrypted family synchronization

The Android implementation uses the current Supabase Auth REST API and four RPC endpoints (owner metadata, encrypted read, atomic write, separately confirmed account deletion). The metadata request avoids downloading the encrypted payload twice on a mobile connection. Only an HTTPS `*.supabase.co` project URL and modern `sb_publishable_...` application key enter the client. Account passwords are sent to Auth, never retained; access and rotated refresh tokens are encrypted with a device-bound AES-GCM AndroidKeyStore key. A separate family backup passphrase encrypts the snapshot before upload. Neither the server nor this device vault stores that passphrase.

The snapshot includes child/progress/session/journey records defined by the portable family schema. It excludes parent PIN material, account tokens, downloaded audio, and packaged Quran/meaning content. New-device login reads the owner's family UUID; restoring and adopting that original UUID requires the parent action and successful decryption. An existing different local family is not silently overwritten or uploaded to that account.

## Live project status — 10 October 2026

The user supplied the existing QuranGarden project, `xdcizsngjmdcqnajsdwk`, in the approved Free organization. The assistant did not create another project or enable paid resources. Two actual remote migrations were applied: `20261010162052` (initial encrypted family service) and `20261010162400` (explicit RLS Auth-helper initplans). The rollback-only verifier's **44 assertions passed** with assertions enabled after the final policy; cleanup confirmed zero Auth users, sessions and snapshots. Security and performance advisors returned no findings. [The live receipt](live-verification-2026-10-10.json) records scope and hashes.

Android and the web source now contain the same HTTPS project URL and active modern **publishable** key. No parent credentials, session tokens or secret/service-role keys are in source. This enables the existing parent opt-in flow after source verification; it does not create a parent account or upload family data automatically. All six [hosted anonymous API checks](public-http-verification-2026-10-10.json) passed at source `0753e958…`: Auth settings 200, four RPC rejections 401/42501, and private schema rejection 406/PGRST106. The [native source CI](../../docs/CLOUD-CONFIGURATION-VERIFICATION-2026-10-10.json) passed with 259 JVM / 34 suites, 88 Python, compile/lint/R8 and no packaging. Real sign-up/confirmation, authenticated HTTP login/logout lifecycle and two-device synchronization remain acceptance checks. The static privacy and deletion pages are still not hosted.

## Activation and verification

1. On a fresh explicitly selected remote Supabase project, apply `schema.sql` once with `apply_migration`; keep `qg_private` out of the Data API exposed schema list. The public RPC wrappers are security invokers, private functions perform explicit owner/session checks, and no client receives direct table write privileges.
2. Run `verification.sql`. It checks grants/RLS, authenticates rollback-only parent fixtures, verifies isolation and immutable family UUIDs, tests missing/stale expected-revision conflicts, refuses anonymous accounts on all RPCs, deletes a previously working fixture session and rejects its same JWT claims, denies direct table/Auth writes, and rolls back all fixtures. Separate account-deletion fixtures check the original family confirmation, cascade removal of all that parent's sessions/snapshot, preservation of another parent, and deletion of an account that never uploaded a snapshot.
3. Run Supabase security and performance advisors and resolve applicable findings. Read the actual server migration history back with `list_migrations`. This workspace has no Supabase CLI, so no local CLI-generated timestamped migration is claimed. `schema.sql` is reproducible source DDL; `owner-policy-initplan.sql` records the applied policy adjustment. Actual remote versions and SQL hashes are recorded in the live receipt; never invent a migration timestamp or blindly reapply CREATE POLICY.
4. Provide `app/src/main/assets/sync/supabase.json` containing `{"url":"https://PROJECT.supabase.co","publishableKey":"sb_publishable_..."}`. This is public project configuration. Do not add secret keys, service-role keys, parent email/password, or tokens. Without configuration the UI reports cloud setup is unavailable while local backup remains usable.
5. Confirm sign-up → email confirmation → password login with a real parent test account, explicit opt-in, encrypted sync, a second device restore, and sign-out/consent revocation. No authenticated end-to-end success is claimed before these checks are actually run.

Server ownership comes only from `auth.uid()` and the still-live `auth.sessions` record, never client input or `user_metadata`. Every first upload uses expected revision `null`; updates match the exact current revision and original family UUID atomically. A conflict returns `conflict` and the client re-reads/merges instead of blind replacement. Encrypted payloads are bounded to 16 MiB plus the portable encryption envelope's 128-byte budget. Both the RPC and table constraint require the first 12 bytes `514745310000000100033450`, matching QGE1, format version 1 and PBKDF2 210,000 iterations; arbitrary plaintext and unsupported/weak-KDF headers are rejected. The server checks the envelope structure; AES-GCM authentication and actual snapshot parsing happen only on the device after the separate passphrase unlocks it.

Sign-out calls Auth with `scope=local`; consent revocation erases this device's encrypted session and receipts. Other devices' sessions and the encrypted cloud backup remain. Local revocation can succeed offline; server session revocation requires a successful network logout. Access to these RPCs additionally rejects an Auth session once it has been removed server-side.

The current official Auth implementation was checked directly on 2026-10-07: [the Logout handler](https://github.com/supabase/auth/blob/master/internal/api/logout.go) chooses `models.LogoutSession` for local scope inside a database transaction and sends HTTP 204 after that transaction succeeds. [The session model](https://github.com/supabase/auth/blob/master/internal/models/sessions.go) implements `LogoutSession` by deleting the matching session row. This supports the additional `auth.sessions` existence check used by these RPCs. General Data API policies without that check still accept unexpired access JWTs after logout, as explained in [the sign-out documentation](https://supabase.com/docs/guides/auth/signout). An actual hosted-project login/logout/stale-JWT check remains part of activation verification; a manually missing session fixture alone is not claimed as end-to-end logout verification.

HTTP response bytes are bounded and decoded as strict UTF-8. Invalid JSON, invalid encoding and network exceptions produce generic errors without response payloads or nested server/network causes. Credential and HTTP-response `toString()` methods redact private fields.

## Explicit account deletion

`SupabaseAuthClient.deleteAccount(session, familyId)` calls `qg_delete_parent_account` and
reports success only for the strict boolean response `{"deleted":true}`. Root UI must obtain
fresh parent authorization and explicit permanent-deletion confirmation before calling it.
The private function checks the permanent authenticated owner and still-live Auth session,
locks that owner's Auth user/session and encrypted snapshot, and verifies the original stored
family UUID. Only that `auth.users` row is deleted; its owned Auth sessions and encrypted
family snapshot cascade. Anonymous and revoked sessions cannot call the operation.

An account with no uploaded snapshot can also be deleted: the web client sends a null family
confirmation in that case; an existing snapshot always requires its exact immutable UUID.
This action preserves Android local learning data, downloaded recordings, exported `.qge`
files and other devices' offline copies. Existing access JWTs may remain cryptographically
valid until expiry, but these RPCs reject the removed owner/session immediately.

The static deletion page and privacy deployment draft live in `web/`. They are source
artifacts, not an active hosted endpoint. Project configuration is active; the user supplied
the display developer name `ajilika technologies` and public support `ajilika.tec@gmail.com`.
Production HTTPS hosting, verified contact/recovery operation, provider retention and hosted
account deletion verification remain necessary before using a public privacy/deletion URL.
No real account has been deleted by these fixtures.

## Documentation checked

Supabase skills and official documentation were read on 2026-10-07. The markdown changelog endpoint was requested but the web reader rejected its content type; the official HTML changelog was reviewed instead. The native adapter does not depend on the deprecated framework adapters or legacy JWT application keys.

- [Official changelog](https://supabase.com/changelog)
- [Publishable and secret API keys](https://supabase.com/docs/guides/getting-started/api-keys)
- [Password authentication and confirmation](https://supabase.com/docs/guides/auth/passwords)
- [User management and deleting Auth users](https://supabase.com/docs/guides/auth/managing-user-data)
- [Official Auth OpenAPI: signup, token grants, scoped logout](https://github.com/supabase/auth/blob/master/openapi.yaml)
- [RLS and ownership](https://supabase.com/docs/guides/database/postgres/row-level-security)
- [Explicit grants and exposed API objects](https://supabase.com/docs/guides/api/securing-your-api)
- [Anonymous sign-ins use the authenticated role](https://supabase.com/docs/guides/auth/auth-anonymous)

No Android package is generated by this backend work. Backend provisioning/deployment and cloud verification must be recorded separately from local source tests.
