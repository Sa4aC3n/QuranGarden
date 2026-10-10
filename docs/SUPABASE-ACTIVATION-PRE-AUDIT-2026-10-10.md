# Supabase live activation pre-implementation audit — 10 October 2026

Starting Git SHA: Remote main b228a8dcd67c29b51041aa587d7136a0ef544f5b; source verification CI 37939233920 passed. Local git index is historical because checked source was published through Git Data; compare file blobs to remote before publishing.

Git Status: Existing documentation updates and the continuation receipt are local; a separate owner is repairing alias validation. No reset, deletion, or force-push is permitted.

Current Architecture: Native Android optional parent Auth + encrypted family snapshots; public RPC invokers delegate to private owner/session-checked functions. Room v2 remains unchanged.

Existing Relevant Features: Auth client, encrypted token vault, CAS transport, guarded family restore/merge, explicit account deletion, SQL DDL and rollback verifier. Supabase project supplied by the user is QuranGarden/xdcizsngjmdcqnajsdwk, ACTIVE_HEALTHY, eu-west-3, PostgreSQL 17.11, in the approved organization pgwuakrbexvgdopixecw. Current org plan/tier are free/tier_free. No new project, paid resource or billing change is needed.

Existing Tests: 256 JVM / 34 suites and 63 Python passed at the source SHA; backend web 15 Node cases passed historically. SQL fixtures existed but have not yet run live. Project public/private tables and migration history are empty; auth.users count is zero and no custom Auth user/session triggers exist. Auth session user FK cascades; required columns accept the fixture inserts; plpgsql.check_asserts is on.

Known Defects: Existing deployment instructions incorrectly favor execute_sql for DDL; the remote MCP migration tool records actual migration history and is the supported DDL path. Source default config is absent, so Android cannot use the supplied live service yet. Real parent Auth and two-device behavior have no acceptance evidence.

Requirement Gaps: Apply and verify server schema, enable only public application configuration, check hosted anonymous access boundaries, then run native source CI. Actual signup/email confirmation, parent opt-in, authenticated device synchronization and account lifecycle remain separate checks.

Files Expected To Change: This audit; backend/supabase/{README.md,schema.sql,provisioning-status.json}; live verification/migration evidence JSON; app/src/main/assets/sync/supabase.json; web/public-config.mjs; bounded public HTTP verification script/workflow; phase/status docs. Keep schema SQL reproducible, and record the actual migration version returned by the server without inventing timestamp filenames.

Files That Must Not Be Touched: REQUIREMENTS.md, SPEC-KIT.md, MASTER-PROMPT.md; original Quran/meaning/audio timing assets; existing Room v1/v2 schemas; signing credentials. No package, APK/AAB, or actual parent credentials.

Migration Impact: First additive remote schema migration only, after confirming qg_private is absent. No existing QG or real parent rows will be changed. CREATE POLICY is not blindly reapplied. Remote history is read back after application; CLI is not installed here, so no local CLI-generated migration is claimed.

Security/Privacy Impact: One encrypted snapshot per Auth owner; no child plaintext/PIN/tokens/scripture uploaded. RLS plus no direct table grants; empty search_path on functions; public invokers and private definers; live Auth session required even after logout/deletion; CAS and immutable family IDs. Publishable sb_publishable key only, never legacy/secret/service_role. Fixtures are generated .invalid identities inside BEGIN/ROLLBACK and invoke no email/Auth APIs. Check rollback leaves zero fixtures.

Quran Content Impact: None. Production religious review remains blocked; do not mark it complete through cloud activation.

Implementation Plan: Review current official changelog/docs and a second source audit; inspect fresh project/Auth; apply one named remote migration; run rollback verifier and check fixture cleanup; inspect security/performance advisors; save public project configuration; run hosted anonymous smoke boundaries and native no-packaging source verification; publish checked batches to main and update exact evidence.

Acceptance Tests: Native 256-test baseline preserved; SQL grants/RLS/invoker assertions, first upload, metadata/read, stale/missing revision conflicts, immutable-family mismatch, foreign owner isolation, malformed envelopes, direct writes denied, anonymous/revoked sessions denied, owner deletion cascade and preservation of another parent, account with no snapshot deletion; rollback leaves all fixture users/sessions/snapshots absent. HTTP public configuration/auth settings reachable, anonymous RPCs and private schema access rejected, no account creation or email. Source compile/test/lint/R8 and no-APK graph/outputs. Device Auth/sync/offline tests remain pending under the packaging restriction.

Official reference review: changelog.md was requested but the web tool refused text/markdown; official HTML changelog reviewed instead. PostgreSQL 15.19/17.11 breaking-change entry was read: this schema uses no ltree/btree_gist indexes, legacy PGP encryption or custom operators. Family AES-GCM encryption happens on the device. Current function/security docs and RLS best practices were reviewed; no framework SDK adapter is added.

## Advisor follow-up audit before adjustment

The first remote migration and rollback verification succeeded. Cleanup confirmed zero users, sessions and snapshots. Security advisor has no findings; performance advisor reports auth_rls_initplan for the owner's anonymous-claim predicate. Replace the nested SELECT/coalesce form with an explicit scalar `(select auth.jwt())` before extraction in USING and WITH CHECK. Ownership, permanent-account rejection, table grants and live-session RPC checks stay the same. Apply one named ALTER POLICY migration, rerun all rollback assertions and cleanup, and rerun both advisors. Record both actual server versions and SQL hashes. This adjustment changes no existing row or religious content.

Verification hardening before publication: set plpgsql.check_asserts ON locally inside the rollback verifier itself, so later executions cannot silently omit positive assertions. This changes no persistent database setting or fixture scope; rerun that exact source and its cleanup before recording the final verification hash.

## Final source verification — 10 October 2026

Published source `0753e958138a29ecf0a82f896e50453fa90f1077` passed [CI 38068487968](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38068487968). Independently downloaded XML reports confirm **259 JVM cases in 34 suites**, zero failures/errors/skips, including all **12 ChildProfileEditTest** cases and the three new alias regressions. The completed job logs confirm 88 Python fixtures passed. Debug/release and AndroidTest source compilation, both lint variants (0 errors, 0 warnings, 15 informational findings each), R8 and no-packaging checks passed. Room schemas 1/2 matched local original bytes. Device and package jobs were skipped; no APK/AAB was created. [The exact receipt](CLOUD-CONFIGURATION-VERIFICATION-2026-10-10.json) records source and ZIP digests.

Hosted [anonymous HTTP evidence](../backend/supabase/public-http-verification-2026-10-10.json) confirms six checks passed. Real parent Auth/email confirmation, authenticated HTTP lifecycle, two-device synchronization, hosted pages, device acceptance and production content approval remain separate, incomplete checks.
