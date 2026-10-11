# Quran Garden | حديقة القرآن

Native Kotlin/Compose Android project. The supplied REQUIREMENTS.md, SPEC-KIT.md and MASTER-PROMPT.md remain the product contracts.

## Current delivery

The current source prepares version 0.2.0. Production readiness and the actual verification evidence are tracked in [the Arabic status report](docs/STATUS-AR.md) and [release readiness](docs/RELEASE-READINESS-2026-10-07.md). The [three-contract coverage audit](docs/CONTRACT-COVERAGE-2026-10-09.md) maps implemented foundations and remaining product work against REQUIREMENTS, SPEC-KIT, and MASTER-PROMPT; the complete product is still partial.

The [remaining implementation steps](docs/REMAINING-IMPLEMENTATION-PLAN.md) track phases 0–14 and Final, dependencies and acceptance evidence. Supabase and supporting services must remain at USD 0 per month; the budget does not authorize a paid tier. Application packaging still waits for an explicit user request.

The11 October [child-settings and weekly-plan batch](docs/CHILD-SETTINGS-WEEKLY-PLAN-IMPLEMENTATION-2026-10-11.md)
is implemented locally and awaiting its integrated native CI. It adds a child language/local
avatar and a parent-set single-surah routine, atomic profile/configuration storage and
conservative legacy backup compatibility. The [actual old-codec capture](docs/LEGACY-FIXTURE-CAPTURE-VERIFICATION-2026-10-11.json)
passed295 JVM/37 suites before codec edits; that capture does not verify the new feature.
The existing integrated evidence below remains historical until the new receipt is issued.

- Original Tanzil Uthmani v1.1 Quran assets: all 114 surahs and 6,236 ayahs, immutable text and canonical/checksum validation.
- Arabic/English Compose onboarding, parent gate, child profiles, Quran browsing, garden/reviews/achievements and session resume.
- Child-scoped Room v2 storage with an additive v1 migration, device-bound encrypted parent PIN metadata, persisted throttling and background lock.
- Hidden recall and linking require explicit parent confirmation before durable credit; assisted recall cannot pass; completion/failure events commit atomically.
- Original QuranEnc Arabic Al-Mukhtasar 1.0.0 and English Rowwad 1.0.19 meanings, all 114 surahs/6,236 ayahs in each language, with original footnotes, attribution and checksummed publisher evidence. These general source texts are labelled for parent-guided reading; child adaptations are not implied.
- Saved morning/evening journeys, deterministic review priorities, parent-managed habit anchors and explicit companion/bedtime listening. Listening activity never awards memorization credit.
- A shared journey/Review Center queue, including future or unscheduled material needing extra practice, with factual Arabic/English priority explanations and a bounded parent preview. Viewing the reasons changes no learning credit or schedule.
- Parent-approved audio downloads with Wi-Fi controls, pause/resume/retry/delete and verified local playback. Mishary/Hafs recording intervals come from MP3Quran; MP3 files download only when requested.
- Guided audio with bounded ranges, repetition, pauses, playback speed and an explicit teacher turn; device reading preferences and optional parent-approved habit reminders.
- Editing an existing child's alias and age behind the parent gate while preserving the child's UUID, progress and owned relationships.
- Encrypted portable backups and atomic restore, plus optional manual Supabase synchronization with parent Auth, server ownership checks and revision conflicts. The supplied Free Supabase project is configured and has passed live SQL and anonymous HTTP checks; real parent Auth and two-device operation remain separate acceptance steps.

The latest integrated source at `29564543bdef9ae222779e2c501cbee4733d9d4f` passed [CI run 38070866652](https://github.com/Sa4aC3n/QuranGarden/actions/runs/38070866652): **294 JVM tests in 36 suites**, 88 Python fixtures, debug/release and Android-test source compilation, both lint variants with zero errors/warnings and 15 informational findings each, and R8, without creating an APK or AAB. The [review-queue verification receipt](docs/REVIEW-QUEUE-VERIFICATION-2026-10-10.json) records independently checked XML reports, unchanged Room schemas, actual no-packaging task graph and artifact digest. The [implementation report](docs/REVIEW-QUEUE-IMPLEMENTATION-2026-10-10.md) includes the narrow resource repair and 35 added cases. The [259-test configuration receipt](docs/CLOUD-CONFIGURATION-VERIFICATION-2026-10-10.json), [256-test continuation receipt](docs/CONTINUATION-VERIFICATION-2026-10-09.json) and [195-test baseline](docs/INTEGRATION-VERIFICATION-2026-10-09.json) remain historical evidence for their exact source revisions. Device tests, authenticated cloud operation and production content approval remain separate acceptance steps.

On 10 October, the supplied existing Supabase project was activated on the verified Free plan. Its schema, 44 rollback-only SQL assertions and both advisors passed; [the live receipt](backend/supabase/live-verification-2026-10-10.json) records this independently from Android source tests. All [six hosted anonymous checks](backend/supabase/public-http-verification-2026-10-10.json) passed: Auth configuration is reachable, all four RPCs refuse anonymous callers, and the private schema is not exposed. Public configuration and three alias-export regressions passed the configuration CI and remain covered by the latest native CI above. Real parent signup/email confirmation, authenticated account lifecycle and two-device synchronization remain unverified. The user supplied publisher name **ajilika technologies** and public support **ajilika.tec@gmail.com**; [publisher metadata](docs/PUBLISHER-METADATA-2026-10-10.md) records the completed public display fields. The [bilingual whole-app privacy draft](docs/APP-PRIVACY-DRAFT-2026-10-10.md) covers actual Android/site data flows and passed 30 focused static/source checks. Final policy review, provider retention details, effective date and public hosting remain pending.

The earlier functional preview's build/device evidence is historical and is documented in [its report](docs/FUNCTIONAL-PREVIEW-REPORT.md). Named/dated production content review and sourced child purpose cards remain required. Checked work is published incrementally to `main`; [AGENTS.md](AGENTS.md) records this workflow and the user's packaging restriction.

**No new APK or AAB is generated by default.** The user has deferred APK creation until an explicit request. CI compiles sources and Android-test classes, runs JVM/Room tests, lint and R8, and checks the task graph and outputs. Device/package jobs require a separate explicit `build_apk=true` dispatch.

## Open from another device

The source repository is [Sa4aC3n/QuranGarden](https://github.com/Sa4aC3n/QuranGarden). It is private, so sign in with an authorized GitHub account to download or clone it:

```bash
git clone https://github.com/Sa4aC3n/QuranGarden.git
cd QuranGarden
```

You can also use GitHub's **Code → Download ZIP**. On a phone, extract it inside `ai/QuranGarden`. Open the project root in Android Studio on a development machine. GitHub preserves project source. Family progress moves through an explicitly exported encrypted backup, or configured parent-approved Supabase sync. On a new device, restore the family before creating additional profiles. Generated caches, SDKs, signing keys and private credentials must not be uploaded.

## Build prerequisites

Python 3.10+, JDK 17 or 21, Android SDK platform 36 and build-tools 36.0.0, Gradle 9.3.1. Android SDK licenses must be accepted by the developer using the tools. Dependency versions are pinned in gradle/libs.versions.toml and explained in docs/BUILD-BASELINE.md.

Create ignored local.properties with `sdk.dir` pointing to your installed SDK, or set ANDROID_HOME. The official checksum-pinned Gradle 9.3.1 wrapper is included. Source verification without application packaging:

```bash
./gradlew --no-daemon compileDebugKotlin compileDebugJavaWithJavac testDebugUnitTest compileReleaseKotlin compileReleaseJavaWithJavac lintDebug lintRelease minifyReleaseWithR8
python3 tools/check_no_apk_ci.py --root . --outputs
```

Standalone checks that require no Android downloads:

```bash
python3 -m unittest discover -s tools/tests -v
python3 tools/verify_baseline.py --root .
python3 tools/verify_content.py --root .
```

The last command intentionally returns nonzero until all required production sources, distribution rights, reviewer evidence and checksummed payloads are verified. No production release is permitted at this baseline. Release task prerequisites invoke this check; supported CI must retain these gates and never use Gradle `-x` to exclude them.

CI runs on pushes, pull requests and manual dispatch. Default artifacts contain reports and source build evidence. Check Actions and the dated status report for results. The pinned meaning importer validates the source run, manifest, receipt, all original bytes and canonical references before publishing publisher assets; it preserves pending human review.
