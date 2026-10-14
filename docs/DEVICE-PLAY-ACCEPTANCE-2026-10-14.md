# Installed-device and Google Play acceptance — 14 October 2026

Status: **BLOCKED_PENDING_CURRENT_CANDIDATE_AND_DEVICE_ACCESS**. No APK/AAB was built, installed, reset, uploaded or published in this batch. The package restriction in [AGENTS.md](../AGENTS.md) remains active. A request to finish acceptance does not itself identify or authorize a new package build.

## What was checked and implemented

- The current connected tools expose no Android-device, interactive browser or Google Play publishing connection. The repository's Google Play helper is deliberately read-only; `python3 tools/play_console.py` returned `AUTH_NOT_CHECKED`, `app_created: true`, `connection_verified: false`, with no network request.
- Local `adb` exists at `/workspace/qg-release-toolchain/android-sdk/platform-tools/adb`; it is outside `PATH`. Its first launch aborts because `/home/agent/.android` cannot be created in this managed filesystem. Setting the task-specific `ANDROID_USER_HOME` to a writable project-local directory did not change that result. No extra network permission or signing-file access was requested.
- No local Android emulator executable, `/dev/kvm`, or `/dev/bus/usb` was present. This is an environment observation, not a failed application-device test. There is no current installed candidate accessible here.
- [device_acceptance.py](../tools/device_acceptance.py) now creates a twelve-scenario `NOT_RUN` report, reads an **already authorized, already installed** ADB device when available, and records explicit operator observations with SHA256-bound evidence. It never builds, installs, clears storage, launches instrumentation, changes device settings, takes screenshots, contacts Play or marks a scenario passed from a device probe.
- Seven focused checks passed for false-acceptance prevention, evidence fingerprints, rejection of symlink evidence, multiple/unauthorized devices, serial/path privacy, and unsafe remote APK paths. These are helper tests, not device or Play acceptance.

## Use with an already installed candidate

Create a separate local report per candidate. Substitute the complete source SHA belonging to the actual candidate; do not substitute a newer GitHub SHA for an older installed application.

```bash
python3 tools/device_acceptance.py init \
  --source-commit a1708c238460573ed801cdc0c309f24b98b1a6c2 \
  --report /tmp/quran-garden-device-acceptance.json

python3 tools/device_acceptance.py probe \
  --report /tmp/quran-garden-device-acceptance.json \
  --adb /path/to/android-sdk/platform-tools/adb
```

Use `--package com.ajilika.qurangarden.debug` for an existing debug installation. With multiple connected devices, select one using `probe --serial DEVICE_SERIAL`; the report stores a hashed alias, never the raw serial. Repeat the probe for the other device using the same candidate report. A probe returns API level, package/version and installed APK fingerprints, with `source_commit_binding: UNVERIFIED`, `functional_acceptance: NOT_RUN` and `play_installation: NOT_VERIFIED`. A successful probe does not authorize a build or establish any scenario result.

The reported source SHA is the operator's candidate expectation. **Version code3 is shared by the historical12 October build and current source**, so version/name alone cannot bind the installed candidate to the new features. The release build receipt, artifact digest, package/version and actual installation must be reconciled before accepting the current source. Installed APK fingerprints can be compared between observations; an AAB hash is not directly comparable to the split APKs generated and signed by Play.

Record only an observed result. Evidence should use synthetic family/child aliases and contain no passwords, session tokens, real child details or support-account inbox contents. Evidence files stay local; the JSON records only their filename, size and SHA256. Review the note before sharing the report.

```bash
python3 tools/device_acceptance.py record \
  --report /tmp/quran-garden-device-acceptance.json \
  --case D07 --result PASS \
  --note 'Observed Arabic RTL and TalkBack on the identified candidate; screen/font/device settings are in the attached sanitized record.' \
  --evidence /tmp/sanitized-accessibility-observation.txt
```

This example records a manual attestation; it must not be run as evidence unless that observation actually happened. `PASS` without an existing nonempty evidence file is rejected. `FAIL`, `BLOCKED` and `NOT_RUN` remain valid honest outcomes. A raw logcat or package dump is deliberately not captured automatically. Keep raw evidence outside Git and publish only reviewed, sanitized evidence.

## Actual acceptance sequence

The scenario definitions and detailed success conditions are in the [two-day plan](TWO-DAY-EXECUTION-PLAN-2026-10-14.md). Each remains `NOT_RUN` for the current candidate until directly observed.

| Order | Scenarios | Required observation |
| --- | --- | --- |
| 1 | Candidate identity | Match source/build receipt and actual installation; record API/device aliases and package/version. An obsolete artifact cannot prove the14 October work. |
| 2 | D01, D02 | Fresh install and upgrade/restore on isolated test data, two children, parent lock/lifecycle and preserved/deleted state. Do not run a reset scenario on a real family's data. |
| 3 | D03 | Complete the real learning/review/garden/challenge paths and restart; distinguish reviewed-content availability from a placeholder or a pending library. |
| 4 | D04–D06 | Play both readers, interrupt audio, download the same surah for each, go offline, exercise cancellation, screen-off timer and process death. Merely finding media metadata does not pass these rows. |
| 5 | D07, D08 | TalkBack, large font, RTL, small/landscape screen; record measured startup/memory/responsiveness/battery with device and duration. |
| 6 | S01–S03 | Real parent sessions on two installed devices, offline conflicting edits/merge, account isolation and app/public-page deletion. An HTTP client fixture or one-device simulation is separate service evidence. |
| 7 | P01 | Upload an authorized, signed candidate to internal testing, obtain the tester link, opt in, install from Play and verify the installed candidate. A Console draft or a direct ADB install does not pass P01. |

The existing [FunctionalFlowTest](../app/src/androidTest/java/com/qurangarden/app/FunctionalFlowTest.kt) resets an isolated debug installation and exercises onboarding, PIN protection, parent-confirmed recall, persistence, child isolation, lifecycle lock and Arabic/English UI screenshots. It does **not** prove actual audio playback/download failure, screen-off playback, two-device Auth/sync, TalkBack, production performance or Play installation. It requires an explicitly authorized packaged test application; it was not launched here.

## Google Play handoff and remaining owner actions

The owner-created [Console app](https://play.google.com/console/u/0/developers/6839550047456072292/app/4975960681615790394) and [internal release page](https://play.google.com/console/u/0/developers/6839550047456072292/app/4975960681615790394/tracks/4699950267559527101/releases/1/prepare) are recorded. Actual upload/access remains unverified. The previous signed AAB belongs to source `53fc94f89f7a38182a66f7b356d034ab767e1977` and predates the current additions; do not use it as current-feature acceptance evidence.

The smallest remaining owner participation is:

1. An explicit request for the new candidate package when ready; until then source/receipt preparation proceeds without APK/AAB tasks. Check the highest already uploaded Play version code before selecting the next one.
2. Access to two authorized Android devices with that identified candidate and a synthetic test family. The real mailbox-confirmation step, if required, stays with the account owner; no password or token is posted to chat or GitHub.
3. An authenticated Console session or app-scoped Play access configured outside the repository. Current tools cannot use the owner's browser session. Upload can be performed directly in Console without AI Studio or another intermediary.
4. The owner's real Families, target-audience, IARC, app-access and Data Safety declarations, followed by internal tester opt-in/installation. Prepared [listing files](../publishing/listing/README.md) and [submission draft](PLAY-STORE-SUBMISSION-DRAFT-2026-10-14.md) support these steps but do not attest on the owner's behalf.

No invitations or emails were sent and no Console settings changed. Public production release remains separate from internal testing, human content approval and Google's review or account-specific testing requirements.

## Reproduce helper checks

```bash
cd tools
python3 -m unittest -v device_acceptance_test
```

All seven checks passed in this batch. The report initialized locally for `a1708c238460573ed801cdc0c309f24b98b1a6c2` contains twelve `NOT_RUN` scenarios and zero device probes. It is kept under `.git/`, outside published source, because it is an initial local worksheet rather than device evidence.
