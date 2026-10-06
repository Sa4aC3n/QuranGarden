# Quran Garden — Spec Kit
## Native Android Technical & Product Specification

**Version:** 1.0  
**Companion Document:** REQUIREMENTS.md  
**Architecture Goal:** Maintainable, testable, offline-first, child-safe, Quran-source-safe.

---

# 1. Architecture Principles

1. Local-first / offline-first.
2. Single authoritative local state for active device.
3. Immutable/versioned Quran source data.
4. Clear domain boundaries.
5. No business logic in Composables.
6. No database calls directly from UI.
7. No destructive startup seed/reset.
8. Every child-owned entity is scoped by childId.
9. Deterministic memorization/review algorithms.
10. Religious source content is curated, never runtime-generated.

---

# 2. Suggested Module Structure

```text
:app
:core:model
:core:database
:core:datastore
:core:network
:core:designsystem
:core:quran
:core:audio
:core:common
:core:testing

:domain:memorization
:domain:review
:domain:journey
:domain:garden
:domain:rewards
:domain:parent
:domain:downloads
:domain:sync

:feature:onboarding
:feature:garden
:feature:learn
:feature:review
:feature:achievements
:feature:bag
:feature:parent
:feature:downloads
:feature:settings
:feature:account
:feature:privacy
:feature:about
```

For an early repository, modules may be consolidated if build complexity becomes excessive, but boundaries must remain conceptually intact.

---

# 3. Package Conventions

Example:

```text
com.qurangarden.app
com.qurangarden.core.model
com.qurangarden.core.database
com.qurangarden.core.quran
com.qurangarden.domain.memorization
com.qurangarden.feature.garden
```

Final applicationId must be chosen once and not casually changed after external integrations/signing are configured.

---

# 4. Core Models

## ChildProfile
```kotlin
data class ChildProfile(
    val id: String,
    val parentScopeId: String,
    val displayName: String,
    val ageBand: AgeBand,
    val uiLanguage: AppLanguage,
    val avatarType: AvatarType,
    val avatarRef: String?,
    val createdAt: Instant,
    val updatedAt: Instant
)
```

## AyahKey
```kotlin
data class AyahKey(
    val surah: Int,
    val ayah: Int
)
```

## MemorizationStatus
```kotlin
enum class MemorizationStatus {
    NEW,
    LEARNING,
    MEMORIZED,
    NEEDS_REVIEW,
    STABLE,
    MASTERED
}
```

## AyahProgress
Minimum fields:
```text
childId
surah
ayah
status
firstLearnedAt
lastRecallAt
lastReviewedAt
successfulRecallCount
recentFailureCount
difficultyScore
nextReviewAt
updatedAt
```

Unique key:
`childId + surah + ayah`

---

# 5. Quran Data Layer

Recommended logical entities:

```text
Surah
Ayah
JuzMapping
PageMapping
QuranContentManifest
QuranContentVersion
```

Quran content should be imported from a verified licensed/authorized source.

Manifest should include:
```text
schemaVersion
contentVersion
source
checksum
surahCount
generatedAt/importedAt
```

Integrity gate:
- exactly 114 surahs
- expected ayah counts according to selected canonical dataset
- continuous ordering
- unique ayah keys
- non-empty text
- content checksum validation

Never “repair” Quran text with an LLM.

---

# 6. Religious Content Model

```text
DailyPurposeCard
id
type
originalArabic
englishTranslation
sourceName
sourceReference
childExplanationAr
childExplanationEn
ageBandMin
ageBandMax
practicalActionAr
practicalActionEn
verificationStatus
reviewer
contentVersion
```

`verificationStatus`:
- DRAFT
- PENDING_REVIEW
- VERIFIED
- REJECTED

Production query MUST filter to VERIFIED.

---

# 7. QGMM Session State Machine

A memorization session is a state machine, not a collection of disconnected buttons.

```text
WHY
 -> LISTEN
 -> SEE
 -> UNDERSTAND
 -> REPEAT
 -> PRACTICE
 -> RECALL
 -> CONNECT
 -> VERIFY
 -> COMPLETE
 -> SCHEDULE_REVIEW
```

Allow age/parent configuration to simplify steps, but never mark mastery from LISTEN alone.

Example state:

```kotlin
data class MemorizationSessionState(
    val childId: String,
    val ayahRange: AyahRange,
    val step: QgmmStep,
    val repetitionIndex: Int,
    val recallAttempts: Int,
    val mistakes: Int,
    val startedAt: Instant,
    val completedAt: Instant?
)
```

---

# 8. Repetition Engine

Inputs:
```text
range
repeatCount
pauseDuration
mode
reciter
playbackRate
```

Modes:
- SINGLE_AYAH
- RANGE
- CONTINUOUS
- VERSE_BY_VERSE
- TEACHER
- IMMERSION
- CONSOLIDATION

Teacher mode sequence:
```text
PLAY_AYAH
WAIT_FOR_AUDIO_END
PAUSE(configuredDuration)
PROMPT_CHILD
OPTIONAL_REPEAT
NEXT
```

Audio playback lifecycle must survive expected Compose recomposition and respect app/background policies.

---

# 9. Recall Engine

Recall is required for meaningful progression.

Recall types:
- HIDE_FULL_TEXT
- HIDE_WORDS_PROGRESSIVELY
- CONTINUE_AYAH
- NEXT_AYAH
- AUDIO_TO_TEXT_SELECTION
- PASSAGE_RECITATION_PARENT_CONFIRMED

MVP must not claim automated tajweed/recitation correctness unless a validated speech pipeline is implemented.

---

# 10. Ayah Linking Engine

For current ayah N:

```text
N-1 -> N
N -> N+1 (when available/learned)
rangeStart -> N
```

A passage is considered consolidated only after connected recall, not independent isolated ayah recall alone.

Store linking attempts separately if needed:
```text
childId
fromAyah
toAyah
success
timestamp
```

---

# 11. Review Scheduler

Implement a deterministic scheduler inspired by retrieval practice + spaced review principles without claiming a universal medical/scientific optimum.

Possible initial intervals after successful recall:
```text
same day
1 day
3 days
7 days
14 days
30 days
```

These are product defaults and must be configurable by algorithm version.

Failure:
- reduce interval
- raise priority
- potentially change status to NEEDS_REVIEW

Success:
- increment stability
- increase next interval within bounds

Pseudo-score:
```text
priority =
  overdueWeight
+ recentFailureWeight
+ difficultyWeight
- stabilityWeight
```

Daily queue prioritizes:
1. overdue weak ayat
2. recent failures
3. due stable ayat
4. optional reinforcement

If backlog threshold is exceeded, Today’s Journey may become review-only.

Algorithm must expose:
`reviewAlgorithmVersion`

so future upgrades do not silently corrupt interpretation of old data.

---

# 12. Daily Journey Generator

Unique constraint:
`childId + localDate + journeyType`

Journey types:
- MORNING
- EVENING

Generation must be idempotent.

Morning blocks:
```text
WHY_CARD
OLD_REVIEW
LISTEN
NEW_MEMORIZATION
RECALL
LINK
VERIFY
CELEBRATE
```

Evening:
```text
RECALL
SMART_REVIEW
VERIFY
MEANING
CONNECTED_RECITATION
CLOSING_CARD
```

If no new memorization is appropriate:
replace NEW_MEMORIZATION with REVIEW_CARE.

---

# 13. Habit Anchors

```text
HabitAnchor
id
childId
type
labelAr
labelEn
optionalClockTime
enabled
journeyType
```

Types:
- AFTER_FAJR
- AFTER_BREAKFAST
- AFTER_SCHOOL
- AFTER_MAGHRIB
- AFTER_BRUSHING_TEETH
- CUSTOM

Notifications are optional helpers, not the core habit model.

---

# 14. Garden Progress

Garden must derive from durable achievements.

Example:
```text
GardenUnlockRule
eventType
threshold
assetKey
```

Events:
- AYAH_MASTERY_COUNT
- SURAH_COMPLETED
- JUZ_COMPLETED
- REVIEW_MILESTONE
- CONSISTENCY_MILESTONE

Use idempotent reward keys:
`childId + ruleId + milestoneInstance`

Never duplicate rewards after process restart/sync.

---

# 15. Parent PIN

Requirements:
- never store plaintext PIN
- salted slow hash
- secure storage for required metadata
- attempt throttling / lockout policy
- auto-lock Parent Zone after app background timeout
- child cannot reach destructive/account screens without parent gate

Do not invent insecure “1234 recovery”. Recovery must use a parent-authorized account/device flow.

---

# 16. Database

Room is local source of truth.

Suggested tables:
```text
child_profiles
memorization_plans
ayah_progress
recall_attempts
review_schedule
daily_journeys
daily_journey_items
habit_anchors
daily_purpose_cards
garden_unlocks
rewards
badges
activity_events
downloads
parent_settings
sync_metadata
```

Quran canonical data may be in:
- bundled read-only DB, or
- controlled imported database

Do not mix mutable child progress with immutable Quran source updates without clear migration/version boundaries.

---

# 17. DataStore

Use for small settings:
- selected child
- theme
- language
- parent session state metadata
- audio preferences
- notification preferences
- download preferences

Do not use DataStore as a replacement for relational progress data.

---

# 18. Offline Repository Pattern

UI -> ViewModel -> UseCase -> Repository -> Local DB

Optional:
Repository -> SyncCoordinator -> Remote

Rules:
- UI observes local data.
- Remote writes do not directly become UI source.
- successful remote sync reconciles into local.
- conflict policy is explicit.
- never overwrite newer progress blindly.

---

# 19. Optional Cloud Sync

Cloud is optional and must be adapter-based.

Syncable domains:
- child profiles
- plans
- progress
- review schedule
- garden/rewards
- settings as appropriate

Use:
- stable UUIDs
- updatedAt
- version/revision
- tombstones for deletes where needed
- idempotent upserts

Do not sync raw child microphone recordings by default.

---

# 20. WorkManager

Use for:
- resumable content/audio maintenance where appropriate
- sync
- scheduled maintenance
- retryable download jobs if architecture requires it

There must be ONE authoritative WorkManager initialization strategy.

Add a test/build gate that catches duplicate initializer/configuration conflicts.

---

# 21. Media3

Use a centralized playback service/controller abstraction.

Required states:
```text
IDLE
PREPARING
PLAYING
PAUSED
WAITING_FOR_CHILD
COMPLETED
ERROR
```

Support:
- ayah queue
- range queue
- repeat
- teacher pauses
- downloads/local URI
- audio focus
- interruptions
- resume policy

---

# 22. Downloads

Download state:
```text
NOT_DOWNLOADED
QUEUED
DOWNLOADING
PAUSED
COMPLETED
FAILED
```

Asset identity should include:
`reciter + surah/ayah/range + contentVersion`

Validate downloaded assets before marking complete where possible.

Storage deletion must not delete Quran progress.

---

# 23. UI Design System

Design tokens:
- spacing
- radius
- typography
- elevation
- motion
- semantic colors
- Quran typography
- child touch target sizes

Components:
- GardenCard
- QuranAyahCard
- JourneyStepCard
- ParentMetricCard
- RewardCard
- ProgressRing
- SurahStation
- GentleDialog
- AudioControls
- RecallReveal
- VerifiedSourceBadge

Arabic and English layouts must be first-class.

Do not hardcode layout direction assumptions.

---

# 24. Quran Display

Separate Quran typography from UI text.

Features:
- Quran font configuration
- scalable size
- ayah number marker
- focus mode
- meaning toggle
- translation toggle

Never alter Quran orthography to fit layout.

---

# 25. Navigation Graphs

Suggested:

```text
RootGraph
├── OnboardingGraph
├── ChildGraph
│   ├── Garden
│   ├── Learn
│   ├── Review
│   ├── Achievements
│   └── Bag
└── ParentGraph (PIN gated)
    ├── Dashboard
    ├── Children
    ├── Plans
    ├── Reports
    ├── Rewards
    ├── Downloads
    ├── Account
    ├── Privacy
    └── Settings
```

Deep links into ParentGraph must still pass authorization gate.

---

# 26. Child Isolation

Every query for mutable child data must scope by childId.

Tests:
- child A cannot see child B progress
- changing selected child updates all flows
- delete child A does not affect B
- restore/sync preserves ownership
- reward keys cannot cross profiles

---

# 27. Multiple Languages

Resource strings:
```text
values/strings.xml
values-ar/strings.xml
```

Arabic is product default where feasible, but respect device/app language configuration.

Curated content has explicit AR/EN fields.

Do not run religious content through runtime translation.

---

# 28. Notifications

Tone:
- gentle
- optional
- parent configurable

Good:
“حديقتك تنتظر آية صغيرة 🌱”

Bad:
“ستفقد إنجازك!”
“لم تحفظ اليوم!”

Habit-anchor reminders may be scheduled at a parent-selected approximate time when needed.

---

# 29. Privacy Model

Classify data:

## Local child data
- alias/name
- avatar
- progress
- plans
- review history

## Optional synced data
Explicitly documented.

## Sensitive/avoid
- raw voice recordings
- unnecessary precise location
- advertising profile

No precise location is required for product functionality.

---

# 30. Content Provenance

Create:
`docs/CONTENT-PROVENANCE.md`

For every production Quran/audio/religious dataset:
- source
- license/permission
- version
- retrieval/import date
- integrity method
- allowed use
- reviewer/approval status

Build/release must fail or block promotion if required provenance is missing.

---

# 31. Testing Matrix

## Unit
- QGMM state transitions
- scheduler
- journey generation
- rewards
- linking
- scoring

## Database
- CRUD
- child isolation
- migrations
- constraints
- cascade behavior

## Quran Integrity
- 114 surahs
- counts
- ordering
- checksum
- no duplicates

## UI
- Arabic RTL
- English LTR
- font scaling
- critical navigation
- parent gate

## Offline
- cold start offline
- memorization offline
- review offline
- downloaded audio
- restart/recovery

## Process Death
- active session recovery policy
- playback recovery
- daily journey state

## Release
- assemble/bundle release
- R8/minification where enabled
- baseline/startup profile if used
- no debug/test seed code

---

# 32. Performance

Targets:
- fast garden launch from local state
- no blocking DB/network on main thread
- lazy load heavy garden assets
- memory-safe image/audio handling
- pagination/lazy lists
- avoid loading entire audio library metadata unnecessarily
- profile startup and jank before release

---

# 33. Security

- no secrets committed
- use local.properties/CI secrets for credentials
- secure parent authentication data
- network TLS
- validate remote content manifests
- signed/versioned content strategy where practical
- release signing outside source control
- dependency/security audit before production

---

# 34. Build Configuration

At implementation time:
- choose stable Android Gradle Plugin/Kotlin/Compose versions compatible together
- compileSdk/targetSdk satisfy current Play requirements
- minSdk selected based on intended device coverage
- Java/Kotlin target aligned
- enable release minification/resource shrinking after validation
- keep rules must be minimal and justified

Never solve R8 problems by disabling optimization globally without investigation.

---

# 35. Git Gate

Every implementation phase must:
1. record starting SHA
2. inspect git status
3. avoid unrelated changes
4. build
5. run relevant tests
6. document changed files
7. review diff
8. commit only after gate passes

No destructive reset of repository.

---

# 36. Phase Gate Rule

Before editing:
- audit current implementation
- identify existing correct functionality
- reuse rather than rewrite
- map requirement -> files/tests

After editing:
- compile
- test
- verify no regression
- update docs
- report exact status

Never claim “complete” with failing tests or TODO placeholders in acceptance-critical paths.

---

# 37. Suggested Delivery Phases

- Phase 0 — Baseline, architecture, source/provenance, build gates
- Phase 1 — Core Quran data + localization + design system
- Phase 2 — Onboarding + Parent PIN + child profiles
- Phase 3 — Garden + navigation + progress foundations
- Phase 4 — Audio + QGMM memorization engine
- Phase 5 — Recall + linking + consolidation
- Phase 6 — Smart Muraja'ah
- Phase 7 — Daily Why + Morning/Evening Journey + habits
- Phase 8 — Meanings + verified learning content
- Phase 9 — Rewards + achievements + garden evolution
- Phase 10 — Parent dashboard + reports + plans
- Phase 11 — Offline downloads + resilience
- Phase 12 — Optional account/sync/backup
- Phase 13 — Private family challenges
- Phase 14 — Accessibility + performance + security hardening
- Phase Final — Full regression, Play readiness, release candidate

Each phase requires its own implementation prompt/document before execution.

---

# 38. Final Engineering Principle

Quran Garden must prefer:
- correctness over speed
- retention over points
- verified content over generated content
- local resilience over cloud dependence
- gentle consistency over pressure
- incremental changes over rewrites
- tests and evidence over optimistic completion claims
