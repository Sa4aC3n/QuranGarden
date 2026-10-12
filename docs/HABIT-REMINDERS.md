# Optional device habit reminders

The source implements optional, gentle local reminders for an existing enabled `HabitAnchor` with a minute-precision `optionalClockTime`. A clock preference and the synced `enabled` flag never grant notification consent. Each device has its own explicit opt-in. This service uses no network, exact-alarm permission, cloud service, background audio, or learning/progress writes.

## Integration

`HabitReminderScheduler(context)` exposes:

- `status(childId, anchorId)` → `HabitReminderStatus(optedIn, notificationsAllowed)`; opting in and having system permission are separate states. Both UUIDs scope consent because a restored anchor UUID may appear under more than one child.
- `notificationsAllowed()` → whether Android notification permission, app notifications, and this channel allow delivery.
- `suspend enable(anchor, commitGuard)` → `ENABLED`, `PERMISSION_REQUIRED`, `SYSTEM_SETTINGS_REQUIRED`, `CLOCK_REQUIRED`, `ANCHOR_DISABLED`, `ANCHOR_MISSING`, or `STORAGE_UNAVAILABLE`. The caller must present an explicit parent choice and provide the existing fresh-parent guard. The guard runs immediately before durable device consent is committed.
- `suspend disable(childId, anchorId)` cancels queued work and the visible notification and removes device consent.
- `suspend disableChild(childId)` removes that child's device opt-ins and notifications.
- `suspend reconcileChild(childId, allCurrentAnchors)` cancels deleted/disabled/timeless anchors and reschedules opted-in anchors whose clock changed. It never grants consent to another anchor.
- `suspend refreshSchedules()` reevaluates existing device opt-ins against current Room rows and the current local clock/timezone. Call on a foreground start and after family restore/merge. The non-exported system receiver also calls it after boot, clock, or timezone changes.

The integrated parent habit panel now supports validated optional clock entry/editing (`HH:mm`, including Arabic decimal digits), explicit per-anchor device controls, and opt-in/permission status. Saving a clock never enables notifications. The controller requires the current foreground, child, security epoch and fresh parent grant at commit; the scheduler rechecks the guard after enqueuing and rolls back its own consent generation if it changed.

`MainActivity` now claims each transient permission request once before launching Android 13+ `POST_NOTIFICATIONS`. A request exists only after explicit parent enable and only when that runtime permission is missing. The callback rechecks the same fresh parent/child/epoch before enabling. Background/revoked-grant requests are discarded; later PIN unlock never enables a discarded request. Denial keeps the habit usable. A disabled app notification setting/channel shows an Android-settings explanation without launching another runtime prompt, and callbacks never request another prompt.

The app now refreshes existing schedules on foreground start and after restore/merge, reconciles a child's anchors on content refresh, cancels opt-in/work when an anchor is disabled/deleted or its clock is removed, and cancels child reminders after profile deletion. No reminder is automatically opted in through onboarding, sync or restore.

The parent should see that reminders are optional, approximate, and remain on this device. Turning off an anchor/removing its clock clears its opt-in; turning it back on requires another explicit device choice.

## Delivery guarantees and limits

One-time WorkManager jobs calculate the next local wall-clock occurrence. After delivery or skipping, the worker schedules the next day using the current timezone, rather than adding 24 elapsed hours. Spring gaps move the selected local time forward; fall overlaps select the first occurrence. No exact delivery is promised: Doze and battery restrictions may delay or skip a reminder.

Before delivery the worker checks the durable device-consent generation, current owned Room anchor, clock time, enabled flag, system permission, current timezone and local date. Deleted records and stale generations cannot deliver. Notifications more than 30 minutes late are skipped. A successfully persisted local-day marker suppresses duplicate delivery after worker/process restart. System permission revocation never triggers a permission request from a background worker.

The low-importance notification channel has no sound/vibration/badge by default. Generic Arabic/English copy includes no child's name, anchor label, progress, missed-day message, score, streak, or account data. Tapping it opens the app normally and grants no parent access. Notification metadata does not affect memorization or journey completion. Reminder consent is excluded from the family export/sync model and Android's app backup/device-transfer rules.

## Evidence

The pure schedule suite has 19 tests covering local wall time, crossed-day behavior, duplicate suppression, timezone changes, early/late workers, DST gap/overlap, minute precision, blank optional clocks, Arabic digits and invalid clock input. The 9-test Robolectric device-consent store suite covers default-off behavior, persistence, independent opt-ins, composite child/anchor isolation, corruption/version/identity/time rejection, and the minimal stored metadata schema. All 28 cases passed in source-only CI 37939233920 on b228a8dcd67c29b51041aa587d7136a0ef544f5b within 256 JVM cases. These are JVM/Robolectric cases, not actual-device tests; see [the continuation receipt](CONTINUATION-VERIFICATION-2026-10-09.json).

Debug/release and AndroidTest source compilation, both lint variants and R8 passed in that run, with the no-packaging task graph and output checks. No APK/AAB is authorized. Actual device delivery, permission denial/revocation, reboot, timezone change, Doze delay, and disabled/deleted-child cancellation remain device acceptance checks until separately run on a requested build.
