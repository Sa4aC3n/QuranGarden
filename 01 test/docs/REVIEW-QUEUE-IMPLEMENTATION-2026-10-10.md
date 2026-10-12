# Review Center consistency and parent explanations — 10 October 2026

This batch fixes a specific discrepancy in Phase6: the daily journey could recommend additional review for an ayah with a future or missing due date, while the Review Center omitted it. The center also sorted only by due time. Both now use the same deterministic immediate-care queue, and the selected child's parent panel explains the actual priority.

**Final exact-source verification: PASS.** Source `29564543bdef9ae222779e2c501cbee4733d9d4f` passed [CI38070866652](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38070866652) on 10 October 2026. Independently checked reports confirm **294 JVM cases in 36 suites**, including all 35 added cases, with zero failures/errors/skips; **88 Python fixtures**, debug/release and AndroidTest source compilation, both lint variants with zero errors/warnings and 15 informational hints, R8 and no-packaging checks. [The exact-source receipt](REVIEW-QUEUE-VERIFICATION-2026-10-10.json) records the artifact, schema and task evidence. Device/package jobs were skipped; full product/release acceptance remains partial.

[The required audit](REVIEW-QUEUE-PRE-AUDIT-2026-10-10.md) was recorded before source edits. Starting published main was `d7be8b8353d49b98230f830ee71cc94d74f913b0`, with separately checked `0753e958…` /259-case evidence. The local and first-CI sections below preserve the intermediate outcomes rather than presenting the failed run as successful.

## Behavior

- `ReviewQueue` preserves the previous JourneyGenerator eligibility and every comparator stage exactly. Immediate recommendations include due reviews, NEEDS_REVIEW and recent-attempt care. Difficulty alone does not introduce otherwise healthy future material. Mixed owners and duplicate child/ayah progress are rejected before filtering.
- Typed priorities distinguish due review needing extra practice, extra practice, and scheduled due review. Timing independently distinguishes earlier due time, exact due-now equality, a saved future time, and an unscheduled review. Future/null care is never described as overdue.
- `JourneyGenerator.reviewQueue` delegates to the shared component without changing generation/review version 1, the backlog 10/11 boundary, interval rules, saved daily journeys, or learning credit.
- `ReviewPanelModel` prepares selected-child recommendations and the next future schedule outside Compose. Refreshes update progress/owner/time/presentation together. The future-only footer excludes all ayahs already in the immediate-care queue.
- The full Review Center uses that prepared list and the existing review action. A PIN-protected Parent Zone shows only the selected child's explanation and the first five recommendations, with the correct full count and a localized preview note. Profile/download/backup controls remain reachable for a large backlog. The parent's preview never truncates the child's full queue or journey selection.
- Arabic/default/English labels explain saved practice, including assisted recall or an unfinished linking step. These records alone do not establish an incorrect recitation. Viewing the list or explanations creates no recall evidence, schedule change, reward, parent grant, telemetry or cloud operation.

## Source and verification

The initial twelve implementation/test/resource paths were two core implementation files and two core test files; four app implementation files, one app test file and three localized resource files. The lint follow-up additionally removes three retired definitions from the existing functional resource file in each locale, for fifteen final source/test/resource paths overall. Original product contracts, religious assets, ReviewEngine, Room schemas 1/2, portable family v1, cloud configuration/SQL and packaging workflows are unchanged.

Meaningful new native cases: **21 ReviewQueueTest**, **1 JourneyGenerator integration/backlog case**, and **13 ReviewPanelModelTest**. Coverage includes priority/timing boundaries, deterministic tie breaks across shuffled input, future/null care, owner/duplicate rejection, preservation of schedules/evidence, actual journey/center agreement, child switch, truthful future footer, defensive immutable lists and bounded parent preview.

Initial local verification after source edits, before the first CI run:

- All **88 Python fixtures passed**.
- `tools/verify_baseline.py --root .`: PASS.
- `tools/check_no_apk_ci.py --root .`: PASS for workflow/source inspection; the new Gradle task graph and output checks still require CI.
- New XML resources parsed with matching names/placeholders; default and explicit Arabic are byte-identical; new resource references resolve. Text/newline/control/whitespace checks passed.
- Two independent source reviews confirmed the old filter/full-comparator behavior is preserved. One UI issue was found and repaired before publication: an unbounded parent backlog ahead of management controls. This review is inspection, not executed JVM or device evidence.

This environment has no installed Gradle/Kotlin compiler or Android SDK; native verification ran in the default GitHub source CI. No APK/AAB or device job was requested or run.

## Remaining scope

The queue consistency and factual explanation slice is implemented; full Phase6 and Phase10 remain partial. Alternative recall modes, connected-passage/linking evidence, linking-based priority, per-child language/avatar/start/weekly plans, full parent reports, garden/rewards and other roadmap tasks remain separate. Real parent Auth/email/two-device cloud acceptance, public privacy/deletion hosting, human production-content approval and physical-device/release checks are still incomplete. See [the full phase plan](REMAINING-IMPLEMENTATION-PLAN.md).

## First CI result and resource follow-up

Source `5ac18decf5fe047e92b4c406383b3c5cd57ab73f` / [CI38070161559](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38070161559) compiled debug/release and AndroidTest source. Independently downloaded artifact 11676028843, SHA-256`8f741928d31b540616c9e5d268417633c2ab1240ea19eb95eadeebfb61cb75dc`, contains XML confirming **294 JVM cases in 36 suites, zero failures/errors/skips**, including all 35 new cases. However the overall run **FAILED** at lintDebug: one PluralsCandidate and three UnusedResources findings. LintRelease/R8/output acceptance did not finish. Device/package jobs remained skipped. This is partial evidence, not a successful final source check.

The follow-up audited before repair replaces the parent-preview count with proper localized plural handling and removes only the three retired Review Center resource definitions. It changes no queue logic, tests, schema, assets or lint rules. That narrow repair was verified by the full successful run below.

## Corrected final CI and independent artifact verification

[CI38070866652](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38070866652) completed successfully at `2026-10-10T17:23:47Z` for corrected source `29564543bdef9ae222779e2c501cbee4733d9d4f`, tree `9a372f7daa47eb30672ad72476dc80e28f146cac`. Verification job 114267818989 succeeded; device 114269825297 and package-debug 114269825644 were skipped. No lint suppression/rule change or application packaging occurred.

Artifact 11676648033 contains 101 entries and has independently matched SHA-256 `6aa5f7c5cbf3a0bb0c156ada30ed1052db1cd34e541162f72cc7f143efb6b02b`. All 36 native XML suites total 294 cases, zero failure/error/skip; ReviewQueueTest 21 and ReviewPanelModelTest 13 passed, and JourneyGeneratorTest now has 11 cases including the new integration case. Both lint XML files contain 15 Hint findings and no error/warning. The release R8 mapping exists. Room 1/2 bytes, identities and 5/11 table counts are unchanged. Completed logs confirm 88 Python fixtures and both task/output no-packaging gates; the actual exported Gradle task graph passed an independent local audit. The ZIP contains no APK/AAB.

The production-content gate correctly remains BLOCKED. These source results do not prove physical parent-gate expiry/RTL/TalkBack operation, actual recitation/download behavior, authenticated cloud operation, human content approval or production readiness. The separate whole-app privacy HTML/documentation batch was published at `1c7851de7d142495452a9e6215d01f15f252dd3b` without changing the tested native bytes.
