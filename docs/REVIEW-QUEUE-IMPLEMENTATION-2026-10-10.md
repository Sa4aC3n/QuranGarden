# Review Center consistency and parent explanations — 10 October 2026

This batch fixes a specific discrepancy in Phase6: the daily journey could recommend additional review for an ayah with a future or missing due date, while the Review Center omitted it. The center also sorted only by due time. Both now use the same deterministic immediate-care queue, and the selected child's parent panel explains the actual priority.

[The required audit](REVIEW-QUEUE-PRE-AUDIT-2026-10-10.md) was recorded before source edits. Starting published main was `d7be8b8353d49b98230f830ee71cc94d74f913b0`, whose native source evidence remains the separately checked `0753e958…` / 259-case receipt. New native verification for this batch is **pending** at this implementation record; none of the 35 new cases is claimed passed yet.

## Behavior

- `ReviewQueue` preserves the previous JourneyGenerator eligibility and every comparator stage exactly. Immediate recommendations include due reviews, NEEDS_REVIEW and recent-attempt care. Difficulty alone does not introduce otherwise healthy future material. Mixed owners and duplicate child/ayah progress are rejected before filtering.
- Typed priorities distinguish due review needing extra practice, extra practice, and scheduled due review. Timing independently distinguishes earlier due time, exact due-now equality, a saved future time, and an unscheduled review. Future/null care is never described as overdue.
- `JourneyGenerator.reviewQueue` delegates to the shared component without changing generation/review version1, the backlog10/11 boundary, interval rules, saved daily journeys, or learning credit.
- `ReviewPanelModel` prepares selected-child recommendations and the next future schedule outside Compose. Refreshes update progress/owner/time/presentation together. The future-only footer excludes all ayahs already in the immediate-care queue.
- The full Review Center uses that prepared list and the existing review action. A PIN-protected Parent Zone shows only the selected child's explanation and the first five recommendations, with the correct full count and a localized preview note. Profile/download/backup controls remain reachable for a large backlog. The parent's preview never truncates the child's full queue or journey selection.
- Arabic/default/English labels explain saved practice, including assisted recall or an unfinished linking step. These records alone do not establish an incorrect recitation. Viewing the list or explanations creates no recall evidence, schedule change, reward, parent grant, telemetry or cloud operation.

## Source and verification

Twelve implementation/test/resource paths changed: two core implementation files and two core test files; four app implementation files, one app test file and three localized resource files. Original product contracts, religious assets, ReviewEngine, Room schemas1/2, portable familyv1, cloud configuration/SQL and packaging workflows are unchanged.

Meaningful new native cases: **21 ReviewQueueTest**, **1 JourneyGenerator integration/backlog case**, and **13 ReviewPanelModelTest**. Coverage includes priority/timing boundaries, deterministic tie breaks across shuffled input, future/null care, owner/duplicate rejection, preservation of schedules/evidence, actual journey/center agreement, child switch, truthful future footer, defensive immutable lists and bounded parent preview.

Executed locally after source edits:

- All **88 Python fixtures passed**.
- `tools/verify_baseline.py --root .`: PASS.
- `tools/check_no_apk_ci.py --root .`: PASS for workflow/source inspection; the new Gradle task graph and output checks still require CI.
- New XML resources parsed with matching names/placeholders; default and explicit Arabic are byte-identical; new resource references resolve. Text/newline/control/whitespace checks passed.
- Two independent source reviews confirmed the old filter/full-comparator behavior is preserved. One UI issue was found and repaired before publication: an unbounded parent backlog ahead of management controls. This review is inspection, not executed JVM or device evidence.

This environment has no installed Gradle/Kotlin compiler or Android SDK. Debug/release and AndroidTest source compilation, all native suites, lint/R8 and actual no-packaging task/output checks must run in the default source CI for the published batch. No APK/AAB or device job has been requested or run.

## Remaining scope

The queue consistency and factual explanation slice is implemented; full Phase6 and Phase10 remain partial. Alternative recall modes, connected-passage/linking evidence, linking-based priority, per-child language/avatar/start/weekly plans, full parent reports, garden/rewards and other roadmap tasks remain separate. Real parent Auth/email/two-device cloud acceptance, public privacy/deletion hosting, human production-content approval and physical-device/release checks are still incomplete. See [the full phase plan](REMAINING-IMPLEMENTATION-PLAN.md).

## First CI result and resource follow-up

Source `5ac18decf5fe047e92b4c406383b3c5cd57ab73f` / [CI38070161559](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38070161559) compiled debug/release and AndroidTest source. Independently downloaded artifact11676028843, SHA-256`8f741928d31b540616c9e5d268417633c2ab1240ea19eb95eadeebfb61cb75dc`, contains XML confirming **294 JVM cases in36 suites, zero failures/errors/skips**, including all35 new cases. However the overall run **FAILED** at lintDebug: one PluralsCandidate and three UnusedResources findings. LintRelease/R8/output acceptance did not finish. Device/package jobs remained skipped. This is partial evidence, not a successful final source check.

The follow-up audited before repair replaces the parent-preview count with proper localized plural handling and removes only the three retired Review Center resource definitions. It changes no queue logic, tests, schema, assets or lint rules. A new full source CI on the corrected SHA remains required.
