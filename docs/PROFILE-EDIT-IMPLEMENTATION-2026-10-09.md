# Existing child alias and age editing

This source batch closes the existing-child alias and age editing gap within Phase 2. It does not complete per-child language, avatars, weekly planning, or the full parent dashboard.

The parent page now opens a localized, scrollable profile edit dialog. Alias is trimmed and must contain 1–40 characters; age is chosen from the existing supported age bands. The dialog's request captures the child UUID, the current parent security epoch, and a unique request ID for each opening. Locking, backgrounding, changing children, expiration, opening a PIN gate, or a renewed grant clears its draft. A stale request cannot acquire the authority of a later grant or a reopened dialog under the same grant. Save and cancel callbacks carry that exact request ID, and remembered form input is keyed by it.

`QuranGardenRepository.updateChildProfile` edits only an existing child row through Room `@Upsert`, with the foreground parent authorization guard at transaction entry and before commit. It preserves child UUID, creation timestamp, daily quantity, sessions, attempts, progress, unlocks, journeys, anchors, and companion state. A changed profile receives a strictly increasing update stamp, including after restoring a future stamp; existing sync triggers capture the edit. Unchanged metadata creates no new revision. Entry or precommit revocation rolls back the profile and sync revision together.

The reading-settings header button has its own full-width row with a 56 dp minimum touch height, preventing its competition with both language chips on narrow screens. The existing hidden-recall prohibition is retained.

Local verification on 2026-10-09:

- Baseline safety source gate: PASS. No merged manifest was supplied to the local check.
- Python gate fixtures: 63 tests passed.
- No-APK workflow/task graph/output source check: PASS.
- New profile-edit strings: valid XML, identical keys in default/Arabic/English resources.
- Nine native Room regression tests were added for preserved owned relationships and other-child data, strict future timestamp ordering, invalid requests, both authorization rollback boundaries, no-op edits, deleted-child tombstones, and reopened persistence.

The Android SDK and Gradle are not installed in this workspace; native verification ran in GitHub Actions. [CI 37939233920](https://github.com/Sa4aC3n/QuranGarden/actions/runs/37939233920) **passed** on `b228a8dcd67c29b51041aa587d7136a0ef544f5b`: all nine new Room profile-edit cases passed within 256 JVM tests in 34 suites, debug/release and AndroidTest source compilation, both lint variants, and R8. The independently downloaded artifact and its digest are recorded in [the continuation receipt](CONTINUATION-VERIFICATION-2026-10-09.json).

Current device interaction, screen rotation, TalkBack, large-font layout, and background/expiration behavior remain actual-device acceptance checks. Device and packaging jobs were skipped. No APK or AAB was created.
