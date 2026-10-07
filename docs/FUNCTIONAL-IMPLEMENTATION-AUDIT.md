# Functional application implementation — scoped audit

Date: 2026-10-07. Trigger: user installed the uploaded source preview and reported that the actual application is absent; user instructed searching for trusted content sources.

Starting remote SHA at inspection: 41037464b321aa401cf9911d7660dd2870b4a830. Build-repair snapshot: 54cdf3cb1e676248a94f9ca990e9da3239568482 (compileSdk37 aligns with pinned Compose metadata; CI verification pending).

Local source: previously uploaded native shell, model contracts, safety gates and tests. No unrelated user changes or later remote edits found. Correct existing behavior to preserve: Arabic/English resource separation, native Compose, child-scoped identities, non-destructive startup, single WorkManager strategy, fail-closed production provenance.

Missing actual behavior: Quran payload/provider; onboarding/PIN; persisted profiles/plans/progress; child navigation/garden; memorization/recall/review sessions. The preview must not continue to stand in for those behaviors.

Execution map:

1. Finish build compatibility/debug tests/lint gate before integrating features.
2. Source boundary: acquire original licensed Quran bytes from official source; canonical validation, attributed source page, no generated religious text/meanings/hadith. Audio rights must be explicit; absent approval, do not distribute audio or claim audio/tajweed accuracy.
3. Local foundations: Room child-scoped storage and repository, profile/settings persistence; salted slow PIN hashing, throttled gate, background lock; safe plans and delete-child isolation. JVM security/domain tests and real database tests must distinguish their coverage.
4. Child flows: onboarding → profile → garden; learn/review/achievements/bag navigation observing local state; parent actions behind authorization; actual Quran display only from licensed source.
5. Memorization/review domains: deterministic state transitions, recall and connected-parent verification, versioned spaced-review defaults, no mastery from listening, idempotent durable events. Test failures/backlog/ownership/rewards.

New source ownership during independent preparation: pure model/domain/security code in core:model; Room/repository code in app data; content provider/importer in separate Quran package; UI/ViewModel/resources integrated by root. Independent drafts are not phase completion or promoted until earlier relevant gates pass. Feature integration remains sequential with per-phase reports/evidence.

Expected files: app source/data/UI/resources, core:model domains/tests, catalog/Gradle configuration, content assets/provenance/import tools, CI tests and docs. Preserve original three contracts unchanged. Migration: fresh Room v1 only; never destructive fallback; any subsequent schema change requires explicit migration test. Privacy: local alias/preset only, no photo/mic/location/analytics/cloud; parent authorizes destructive/settings actions. Quran impact: source bytes never edited or generated; release still blocks missing licensed/reviewed audio/meaning/cards.

Acceptance-critical behaviors: persisted isolated profiles/progress, gated parent paths, real Quran display, recall/verification required, deterministic review scheduling, safe restart, AR/EN resources, actual build/JVM/database checks where available. UI rendering alone is insufficient. This increment does not claim all 77 states, 365 reviewed cards, audio licenses, optional sync/challenges or store release completion.
