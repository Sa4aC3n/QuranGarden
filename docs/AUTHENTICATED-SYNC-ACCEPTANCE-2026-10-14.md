# Authenticated sync acceptance — 14 October 2026

**Live authenticated acceptance: NOT_RUN. Two Android devices: NOT_RUN.**

The checked-in read-only preflight is not a substitute for uploading, downloading,
decrypting, merging, conflict resolution, or observing the app on two devices.
Existing anonymous HTTP and SQL checks retain their original, narrower scope.

## Safe preparation completed

`tools/verify_authenticated_sync.py` defaults to a machine-readable `NOT_RUN`
without network activity. The optional `--read-only-session-checks` mode requires
a hidden interactive terminal and two existing parent bearer sessions. Tokens
stay in process memory; do not put them in arguments, files, Git, or chat.

The mode verifies both identities using `/auth/v1/user`, requires the same
confirmed, non-anonymous parent and distinct session identifiers, then compares
`qg_remote_family` metadata. It does not retrieve encrypted snapshots or report
parent identifiers, email addresses, family UUIDs, bearer tokens, or payloads.
Its only success label is `passed_read_only_preflight`. It cannot sign up, send
mail, write data, refresh tokens, log out sessions, or delete accounts.

## Bounded live fixture plan — not executed

1. Use two dedicated confirmed synthetic parents, never a real family. Provisioning
   needs a reviewed account-admin path; no service-role key should enter client
   source, logs, or this harness. No signup/reset email is authorized by this plan.
2. Verify both fixture accounts have no existing cloud snapshot before any write.
   Record only non-sensitive check IDs, HTTP statuses, and pass/fail evidence.
3. Sign parent A in twice with independent Auth sessions; parent B is an isolation
   control. Upload a secular synthetic envelope under a new random fixture family
   UUID. Read the exact envelope/revision with the other A session.
4. Verify parent B cannot read A's metadata/payload or acquire its family UUID.
   Update A at its current revision, reject a stale write, and confirm no overwrite.
5. Refresh one A session and verify the resulting credentials work. Explicitly log
   out that session, then verify its still-unexpired old access token is refused by
   the sensitive RPC because the Auth session is gone.
6. Use the remaining A session to verify deletion rejects a wrong family UUID and
   succeeds for the exact fixture family. Verify old A tokens and refresh tokens
   cannot access the deleted account. Clean up B through its own confirmed deletion.
7. If cleanup fails, stop and report the exact fixture check IDs for administrator
   cleanup. Never broaden a cleanup query beyond the two recorded fixture users.

This plan creates no paid resources, installs no database extensions, changes no
schema or authentication configuration, and requires no Android package.
Neither fixture provisioning nor any of these live mutations occurred in this batch.

## Actual device acceptance still required

On two installed Android devices, verify explicit parent sign-in, same-family
adoption, child identities, local offline progress, upload/download/decryption,
offline edits on both devices, merge without double credit, CAS retry, independent
reader selection, deletion propagation, logout/revocation, and recovery after a
network failure. Record source commit, app version, Android/device versions, and
each observed result. A two-session HTTP test alone cannot close this requirement.

No APK or AAB was built for this work. Creating a new package remains subject to
the user's standing instruction to request it explicitly.
