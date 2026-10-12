# Review queue consistency and priority explanations — pre-implementation audit

Recorded before source changes on 10 October 2026 under MASTER-PROMPT §24. Scope: the shared immediate review queue and its child/parent presentation, within Phase 6 and limited Phase 10.

Starting Git SHA: Published main `d7be8b8353d49b98230f830ee71cc94d74f913b0`; tested native source `0753e958138a29ecf0a82f896e50453fa90f1077`, CI38068487968 PASS. All 615 local source/documentation blobs and modes independently matched main immediately before this phase. Local Git HEAD remains historical because publication uses Git Data API.

Git Status: Preserve the existing checkout/index and all prior published work. No reset, clean, blanket staging, or force-push. This audit is the first change in this phase; source implementations and new tests have not started.

Current Architecture: Room v2 stores child-owned progress. ReviewEngine v1 updates schedules only from verified recall evidence; JourneyGenerator v1 selects deterministic review targets for saved daily journeys. AppViewModel supplies selected-child state; Compose requests existing guarded session actions. Parent Zone is displayed only for its live parent grant and closes on background/expiry.

Existing Relevant Features: Morning/evening journey review selection includes due records, NEEDS_REVIEW and recent failures, ordered by care priority and stable tie-break fields. Review Center currently selects only due timestamps and sorts by time. Child session credit, assisted recall rejection, parent verification, atomic learning events, encrypted backup and optional cloud sync already exist.

Existing Tests: 259 JVM cases / 34 suites, 88 Python fixtures, debug/release and AndroidTest source compilation, lint 0 errors/0 warnings/15 hints per variant, R8 and no-APK checks passed at tested source0753. JourneyGenerator and ReviewEngine have deterministic scheduling/backlog/evidence regressions; Room journey and learning repositories have native atomicity/isolation tests. New queue/presentation tests have not been implemented or executed.

Known Defects: Review Center can omit an ayah that the daily journey recommends for immediate additional care because its due date is future/null. Its timestamp-only order disagrees with the existing journey priority. Its future-review footer can report a date for an ayah already recommended now. Review priorities are not explained to parents. A recentFailureCount is not proof of an incorrect recitation: assistance or incomplete linking can also affect recall evidence.

Requirement Gaps: REQUIREMENTS §11, §14 states27/28 and §16 require smart, deterministic, parent-understandable review; SPEC-KIT §11/12 requires journey/review consistency and backlog handling; MASTER §5/6/12 requires evidence-based balance without weakening mastery. This phase closes queue consistency and factual priority explanations only. Alternative recall modes, full connected-passage evidence and linking-based prioritization remain separate.

Files Expected To Change: New pure shared queue/recommendation model and meaningful domain tests; JourneyGenerator review delegation; AppState/AppViewModel selected-child prepared review presentation; a pure app presentation model/test; limited AppScreen Review Center and selected-child Parent Zone panel; new default Arabic/values-ar/values-en resource files; this audit, completion evidence and current phase/status documentation. Do not perform unrelated feature refactors.

Files That Must Not Be Touched: Original REQUIREMENTS.md, SPEC-KIT.md, MASTER-PROMPT.md; Quran/meaning/audio/source assets; ReviewEngine interval/credit rules and algorithm version; Room entities/DAOs/schemas/migrations; FamilySnapshot v1/codecs or SyncRecordKind ordinals; Auth/cloud/public config/SQL; signing data, existing download/reminder implementation, packaging gates.

Migration Impact: None. Preserve Room v2 schemas1/2 and portable family v1. Extract existing journey comparator/eligibility exactly, without rewriting saved daily journeys, schedules or algorithm versions. Explanations are transient typed derived data, not additional stored learning evidence.

Security/Privacy Impact: Validate one child owner and unique ayah progress at the pure boundary, and require matching selected child when preparing presentation. Child switches/deletion/restore refresh the panel together with progress. The parent explanation panel is rendered only in the existing PIN-protected Parent Zone for the selected child, never copied into every child card. No new parent grant, mutation, telemetry or cloud upload. Existing startSession/parent verification remain the sole action/credit paths.

Quran Content Impact: None. Display existing canonical ayah references, factual schedule/care explanations and neutral learning guidance only; do not generate religious text, add unapproved child WHY/meaning content, or characterize assisted recall as an incorrect recitation. No clinical assessments, missed-day punishments or invented linking scores.

Implementation Plan:

1. Extract existing queue eligibility and full comparator into a shared pure component with typed priority and timing reasons. Preserve selection/order and existing journey version exactly.
2. Make JourneyGenerator.reviewQueue delegate to it; reject mixed owners and duplicate ayahs at the shared boundary.
3. Prepare immutable selected-child review recommendations and the next future schedule outside Composables, excluding all ayahs already in the immediate queue from the future footer.
4. Use those recommendations in the Review Center with gentle localized reasons and unchanged review actions. Add a parent-only selected-child explanation panel for actual priorities and limitations.
5. Add meaningful comparator, boundary, ownership, consistency and presentation cases. Verify source integrity locally, then publish the reviewed batch to main and run default no-packaging CI. Inspect exact CI artifact/XML/digests before claiming PASS.
6. Update phase evidence without closing full Phase6, product, device acceptance, religious review, cloud Auth or release.

Acceptance Tests:

- Overdue weak material precedes healthy due material; NEEDS_REVIEW/recent-failure records with future/null due dates occur in journey and center; difficulty alone does not make healthy future material eligible.
- Exact due-time equality is eligible but never described as overdue. Pure reason labels accurately distinguish due care, additional care and scheduled due review.
- Full ordering remains deterministic when input is reversed/shuffled, including date, failure/difficulty/count and canonical ayah tie breaks. Backlog boundaries10/11 and saved journey selection remain unchanged.
- Healthy future/untouched material is excluded. Empty queues are real empty states; future footer excludes every immediate-care ayah.
- Mixed owners, wrong selected owner and duplicate progress are rejected; rebuilding for another child yields only that child. No progress/date/attempt/reward/revision is mutated.
- Parent explanations disappear with the existing parent lock/background/expiry boundary and cannot authorize any mutation. Child and parent labels are localized Arabic/default/English resource references with touch/accessibility behavior preserved.
- Existing recall, no-farming, journey idempotency, Room isolation and schema tests continue passing in source CI. Required compile/test/lint/R8/content/no-APK checks pass for the exact published source. Physical-device/RTL/TalkBack acceptance remains unexecuted under the packaging restriction.

Verification at audit time: implementation and new native tests pending. No APK/AAB or package/device tasks are authorized.

## Integration review before parent-preview hardening

The initial UI puts all recommendations before profile/download/backup controls. A valid large backlog would make those parent controls difficult to reach. Before final source verification, bound the parent explanation preview to the first five recommendations, retaining the accurate full count and a localized explanation that the complete list remains in the Review Center. This is presentation only: do not truncate the shared queue, change journey targets, hide the child's full queue, or mutate learning records. Verify the preview boundary and complete queue separately. The parent guide needs only factual assisted-recall/incomplete-linking context; no medical/diagnostic disclaimer is needed in the product flow.

## Implementation result before native CI

The shared queue, JourneyGenerator delegation, selected-child immutable presentation, localized center/parent explanations and bounded parent preview are implemented. New native cases:21 queue,1 journey integration,13 presentation (35 total), not yet executed. Local88 Python, source gate, static no-packaging audit and resource/text checks passed. Independent source review found no remaining concrete blocker after the bounded preview repair. Native compile/test/lint/R8 and task/output acceptance remain pending; no APK/AAB or device task ran.

## Lint follow-up audit before resource repair

Source5ac18decf5fe047e92b4c406383b3c5cd57ab73f / CI38070161559 compiled debug/release and AndroidTest source and ran native tests, then failed lintDebug with four errors. One English parent-preview quantity uses a string where plural handling is required; three old Review Center resources are now unused (f_review_due, f_review_empty_title, f_review_empty_body). Correct the preview with a localized plural resource and pluralStringResource using the full queue count, and remove only those obsolete resource definitions from default/Arabic/English functional_strings.xml. This extends the expected localized-resource files narrowly; no parent controls, queue/evidence, schema/assets, lint configuration or global suppression changes. Preserve other functional resources and rerun the required source CI on the corrected published SHA; do not treat the failed run as successful release evidence.

## Final verification outcome

After the audited localized-resource repair, source `29564543bdef9ae222779e2c501cbee4733d9d4f` passed CI38070866652 at `2026-10-10T17:23:47Z`. Independently downloaded/hashed artifact11676648033 (101 entries; SHA-256`6aa5f7c5cbf3a0bb0c156ada30ed1052db1cd34e541162f72cc7f143efb6b02b`) confirms294 JVM/36 suites with zero failures/errors/skips, including21 queue+1 journey integration+13 presentation cases. The completed run confirms88 Python, debug/release and AndroidTest source compilation, lint0 errors/0 warnings/15 hints per variant, R8 and actual no-packaging task/output gates. Room schemas1/2 remain exact original bytes; the actual task graph passed independent local inspection and the ZIP has no APK/AAB. Device/package jobs were skipped. [The final receipt](REVIEW-QUEUE-VERIFICATION-2026-10-10.json) and [implementation report](REVIEW-QUEUE-IMPLEMENTATION-2026-10-10.md) separate this successful source evidence from the intermediate lint failure and still-open device/Auth/content/release acceptance. This closes only queue consistency and factual priority explanations; full Phase6/10 remain partial.
