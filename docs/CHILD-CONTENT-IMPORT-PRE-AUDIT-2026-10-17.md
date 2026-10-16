# Child content import compatibility — pre-implementation audit, 17 October 2026

Starting Git SHA: 37acd45b25ca25bbea887741b5efe2ed0bdc5240
Git Status: no editable Git checkout; fresh clone failed because the installed Git lacks git-remote-https. Work uses exact files fetched through the authorized GitHub connector at this SHA. No existing user checkout is modified.
Current Architecture: native Android/Compose, pure Kotlin content model, offline reviewed-content provider and Python offline staging importer.
Existing Relevant Features: payload-bound named review, rights evidence, canonical references, whole-band eligibility, immutable staging, separate annual original-source library.
Existing Tests: 22 Python importer cases; Android provider and core content suites. Existing HEAD verify job passed in run 38737445517; device job failed independently. Previous source report is not current device acceptance.
Known Defects: Python text limits count Unicode code points; Android counts UTF-16 units. Python accepts embedded C0 controls that the Android provider rejects. The evidence reader checks stat size then performs an unbounded read, allowing a growing file to exceed the declared bound.
Requirement Gaps: an editor can pass offline staging with content the Android boundary refuses; input size must remain bounded during actual reading.
Files Expected To Change: tools/import_reviewed_cards.py; tools/tests/test_reviewed_cards_import.py; docs/HUMAN-CONTENT-IMPORT.md; this audit and the batch result report.
Files That Must Not Be Touched: product contracts, Quran/meaning/audio assets, source approvals/provenance, Room schemas, child state, Android content admission pins, CI packaging configuration.
Migration Impact: none.
Security/Privacy Impact: reject incompatible metadata and bound actual evidence reads; diagnostics must not include supplied text.
Quran Content Impact: no new religious text or approval. Rejection never rewrites supplied content. Human library remains unadmitted.
Implementation Plan: reproduce compatibility failures with secular fixtures; reject disallowed controls and invalid Unicode, count UTF-16 length, bound file reads, run all importer regressions, inspect exact diff and publish one checked batch to main with an expected-HEAD lease and no force.
Acceptance Tests: old secular fixtures pass; disallowed controls and supplementary-character overflow fail; valid line breaks/tabs and exact boundary pass; a file growing after stat is rejected; normal immutable staging and review-binding tests pass.
Local Test Environment: initial sandbox runs failed before test logic because Python TemporaryDirectory ACLs denied access; rerun outside the sandbox requested through automatic review. No source fix will mask environment failures.
