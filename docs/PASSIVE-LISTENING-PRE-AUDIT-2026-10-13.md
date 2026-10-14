# Passive companion and bedtime listening audit — 13 October 2026

This records the contract/source audit and approved plan that preceded the shared app integration. Dedicated policy, runtime, controller and service source were prepared before this durable document was written. This document does not claim to predate those dedicated source files. Manifest, dependency, ViewModel and screen integration had not been changed by the audio agent at this checkpoint.

## Findings from the original contracts

- `REQUIREMENTS.md` 139–158 calls for optional audio-first companion/car/quiet-play use and low-stimulation bedtime listening. Passive listening must not establish mastery.
- `REQUIREMENTS.md` 758 requires safe audio/review restoration where applicable. Its original wording does not require automatic playback restoration.
- `MASTER-PROMPT.md` 359–376 requires centralized Media3, local audio, audio focus, interruptions and error/retry. Player business logic must remain outside Composables.
- `SPEC-KIT.md` 278 requires playback to survive expected recomposition and respect app/background policies. It does not explicitly mandate unrestricted background playback.
- Existing `AndroidAyahAudio` is deliberately foreground-only. `AppViewModel.onBackground()` stops it, and companion continuation is gated by `isForeground()`. This protects hidden recall and teacher/practice sessions, but the same behavior prevents the intended screen-off car/bedtime experience.
- Existing persisted `CompanionState` stores an explicit resume cursor with `autoPlayOnRestore=false`. That invariant must remain.

The original three contracts and religious/source assets remain unchanged.

## Approved implementation boundary

The root approved a separate, explicitly opted passive companion/bedtime service. It does not broaden learning audio permissions.

1. A visible companion or bedtime user action creates a process-only request for the selected existing child, verified canonical ayahs and a finite timer. Child changes, learning/recall/practice/teacher screens, Parent Zone and PIN gates reject the request. The live guard runs again after source IO. Pending preparation is revoked on backgrounding.
2. `com.qurangarden.app.quran.PassiveListeningService` extends Media3 `MediaSessionService`. It owns a clipped, bounded playlist, audio focus, headphone-disconnect handling and the standard foreground media notification. Notification metadata contains a generic mode, public ayah reference and verified reciter name; it contains no child name/ID, family data or learning history.
3. Source selection is internal. A controller cannot submit arbitrary URI/media items. Existing checksum-verified Quran/audio manifests, timing data and `VerifiedAudioFiles` are reused. No audio is downloaded without the existing parent consent flow. Offline playback requires a verified existing download.
4. The timer uses elapsed realtime and keeps advancing while playback is paused. Pausing does not extend consent. Expired/stopped requests cannot resume from a notification. Completion grants no recall, progress, reward or mastery.
5. Screen-off/background may continue an already explicitly started passive lease. Back/close, child selection or deletion, parent/gate entry, hidden learning, restore, logout and task dismissal stop/revoke it. The app must integrate those hooks before activation.
6. No automatic start, sticky restart, boot media receiver, restored lease, persisted background opt-in or playback-resumption playlist. A focus interruption requires an explicit transport action.
7. Only ordinary `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK` and `WAKE_LOCK` manifest permissions are required in addition to existing internet/network access. No microphone or recording permission is requested. The service is not exported and declares `foregroundServiceType="mediaPlayback"`. Media3-session uses the existing Media3 version, 1.8.0.

## Review gates and checkpoint

Prepared source is unactivated until shared integration and source CI pass. Policy/runtime tests cover selected-child and hidden-learning guards, foreground loss during preparation, one-use tokens, stale request/events, finite deadlines across pause, deletion and denied restoration. These are source-level proofs; they do not prove real notification, audio-focus, screen-off/Doze, Bluetooth, car or Android API 26/31/33/36 behavior.

Required device acceptance remains: notification pause/stop, phone-call interruption without automatic resume, headphone disconnect, background start rejection, timer during pause/screen-off/Doze, offline verified recording, child deletion/profile switching and process-death restore without autoplay. APK/AAB creation is not part of this work.

API signatures were checked against the AndroidX Media3 1.8.0 source for `MediaSessionService`, `MediaSession` and `MediaController`, and against the locally cached Media3 common/exoplayer API. Those upstream source files were read for API verification, not copied into app source. Android build/lint and real-device acceptance remain separate gates.

At the dedicated-source checkpoint, the cached standalone Kotlin compiler and JUnit runner passed **25 tests**: 12 `PassiveListeningPolicyTest` cases and 13 `PassiveListeningRuntimeTest` cases. The compiler log was empty; the receipt is `/tmp/qg-passive-source-tests/receipt.json`. Android/controller/service compilation is not included in that standalone proof. Baseline source safety, the no-package CI gate, resource parity and whitespace checks passed.

At the later integration checkpoint, the same standalone runner passed **30 tests**: the original 12 policy cases and 18 runtime cases. New cases cover replacement without service termination, refusal to claim a token in a retiring service instance, late destruction after a new instance registers, bounded foreground retry consent and a changed security epoch. A retiring service releases its session, and the controller waits for that exact generation to be destroyed before a bounded retry of the same still-valid, unclaimed foreground request. This does not automatically recreate consent or resume a prior lease.

Eight additional `PassiveListeningAccessTest` cases are prepared for Android source CI. They exercise real `AppState` ownership/epoch checks, every visible QGMM step, all passage stages, practice/source overlays, settings and every parent gate. They are not part of the 30-test standalone count until their Android source CI runs.

The shared content controller now owns explicit, child/epoch-scoped passive actions, a 5/15/30/60-minute picker and elapsed countdown, lifecycle hooks and navigation revocation. A recreated Activity defers service scope reconciliation while family data loads; after loading it may show the existing saved companion cursor only for the same active child/mode and verified canonical ayahs. It reconnects transport without calling play. A missing/different owner, source or cursor revokes the service. Passive plans and leases are never persisted. The service holds one lazy Room connection, polls its owner's existence with a scoped query at a five-second bound, and closes that connection after cancelling jobs and waiting for any in-flight query. UI deletion/profile switching revokes playback immediately.

Root owns the manifest, Media3-session dependency and ViewModel/screen hooks. Android compile/lint, foreground notification, service-generation behavior on actual Android and the device checklist above remain required validation gates.

No live Supabase changes, paid service, new religious content or new reciter/redistribution claim is introduced.
