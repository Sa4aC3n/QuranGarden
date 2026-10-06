# Phase 0 implementation plan

Scope: new-project engineering baseline only, based on the supplied contracts and baseline audit. Later feature phases remain sequential.

1. Confirm whether an existing source repository is available; otherwise initialize a separate Git repository under the project directory without altering managed workspace Git metadata.
2. Provision Android SDK and Gradle wrapper; check official current AGP/Kotlin/Compose/JDK compatibility and Play API requirements. Record exact selected versions and rationale.
3. Establish native Kotlin/Compose application, AR/EN resource baseline and practical package/module boundaries. Select and document a stable applicationId before configuring external services.
4. Define domain/repository interfaces, child-scoped storage conventions and immutable content boundaries. Do not seed or delete real user data on startup.
5. Create provenance/release gates. Keep Quran/audio/religious payloads absent until sources and permissions are verified. Content infrastructure can be built independently.
6. Establish one WorkManager initialization strategy and a manifest check. Add dependency, secret and destructive-database checks proportionate to the baseline.
7. Add CI and meaningful baseline tests. Run `./gradlew clean`, `./gradlew testDebugUnitTest`, `./gradlew assembleDebug` and appropriate lint. Record actual failures and resolve them before marking PASS.
8. Review diff and changed files; commit only after the phase gate passes. Record starting/ending SHA, command results, remaining blockers and next safe Phase 1 scope.
9. Upload a versioned project archive and reports to the authorized Drive folder; verify metadata after upload. Never include SDK caches, signing keys, secrets or child data.

Acceptance: reproducible debug build and baseline tests pass; source docs preserved; architecture and content boundaries documented; no fabricated religious data; no cloud dependency; no destructive startup; WorkManager initialization checked; exact phase report and Git evidence recorded.

Not delivered by Phase 0: complete learning features, verified source library, signed production APK, Play readiness or cross-device progress sync.
