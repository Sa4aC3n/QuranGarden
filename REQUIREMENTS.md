# Quran Garden — Requirements
## حديقة القرآن | Android Native Quran Memorization for Children

**Document Version:** 1.0  
**Status:** Approved Product Baseline  
**Primary Platform:** Android Native  
**Languages:** Arabic (default) + English  
**Audience:** Children with parent/guardian supervision  
**Core Principle:** Offline-first, child-safe, source-verified Quran learning

---

# 1. Product Vision

Quran Garden is a native Android application that helps children build a loving, sustainable relationship with the Quran through memorization, listening, understanding, recall, revision, and positive family-supported routines.

The product must NOT be a WebView clone. It must preserve the successful “Quran garden/journey” concept while implementing a native, scalable, child-centered memorization system.

The child is the hero of a growing Quran garden. Progress in memorization and revision grows the garden, but Quranic text itself must never be treated as a game object, placed under feet, or used disrespectfully.

---

# 2. Product Goals

1. Help children memorize Quran accurately and gradually.
2. Make Quran a gentle daily routine that can begin and end the child’s day.
3. Teach the child WHY they memorize Quran, not only HOW.
4. Balance new memorization (Ziyadah) with revision (Muraja'ah).
5. Support correct listening and guided repetition.
6. Strengthen recall without looking at the text.
7. Strengthen transitions and links between ayat.
8. Use age-appropriate simplified meanings from verified sources.
9. Give parents meaningful control without turning the experience into pressure.
10. Work offline for core learning.
11. Protect children’s privacy.
12. Support Arabic and English completely.
13. Never generate Quranic/religious source content from unverified AI output.

---

# 3. Non-Goals / Prohibited Behavior

- No WebView implementation as the primary app.
- No fabricated Quran text, ayah numbers, surah metadata, hadith, tafsir, scholar quotes, or religious rulings.
- No AI rewriting of Quran text.
- No public exposure of a child’s real name/photo by default.
- No manipulative streak-loss messages.
- No punishment for missed days.
- No gambling, loot boxes, random paid rewards, or pay-to-progress.
- No ads inside Quran reading/memorization sessions.
- No automatic marking of an ayah as mastered only because it was played repeatedly.
- No destructive reset/seed behavior on normal application startup.
- No cloud dependency for core memorization.
- No comparison that shames siblings/children.

---

# 4. Target Users

## Child
Suggested adaptive age bands:
- 4–6
- 7–9
- 10–12
- 13+

Age bands affect UI density, session length suggestions, explanations, and interaction complexity. They must NOT change Quran text.

## Parent / Guardian
Manages:
- child profiles
- PIN
- plans
- rewards
- review goals
- downloads
- reports
- privacy/account settings
- optional sync

## Future Roles
- Teacher / Halaqah supervisor (post-MVP)
- Private class/group administrator (post-MVP)

---

# 5. Core Learning Method — QGMM

**Quran Garden Memorization Method**

1. WHY — Why am I memorizing?
2. LISTEN — Listen to correct recitation.
3. SEE — Follow the ayah visually.
4. UNDERSTAND — Read a verified age-appropriate simplified meaning.
5. REPEAT — Repeat after the reciter/teacher mode.
6. PRACTICE — Structured repetition.
7. RECALL — Hide the text and retrieve from memory.
8. CONNECT — Link the current ayah to previous/next ayat.
9. VERIFY — Correct mistakes and confirm recall.
10. REVIEW — Schedule future Muraja'ah.
11. GROW — Reflect verified progress in the child’s garden.

No ayah becomes MASTERED solely from passive listening.

---

# 6. Memorization States

Each child/ayah relationship must support at least:

- NEW
- LEARNING
- MEMORIZED
- NEEDS_REVIEW
- STABLE
- MASTERED

State changes must be deterministic, testable, persisted locally, and driven by evidence such as recall/review performance.

---

# 7. Daily Quran Rhythm

## Morning Quran Journey
Configurable habit anchor, not a universal fixed clock time.

Recommended flow:
1. Daily “Why Quran?” card
2. Short old revision
3. Listen
4. New memorization
5. Guided repetition
6. Recall without text
7. Ayah linking
8. Quick verification
9. Positive completion

## During the Day
Optional Quran Companion / Immersion Mode:
- repeat today’s passage
- audio-first
- suitable for car/quiet play
- does NOT count passive listening as mastery

## Evening Quran Journey
Prefer consolidation over heavy new material:
1. Recall first
2. Smart Muraja'ah
3. Verify with recitation/text
4. Simplified meaning/reflection
5. Recite the connected passage
6. Gentle closing message
7. Optional audio/family mode

## Bedtime Mode
- audio-first / very low visual stimulation
- encourage parent-child recitation
- no gamified stimulation immediately before sleep

---

# 8. “Why I Memorize Quran” Daily Content

Create a verified content library, target 365 cards.

Types:
- QURAN
- HADITH
- SCHOLAR
- REFLECTION / PRACTICAL LESSON

Required fields:
- id
- type
- originalArabic
- englishTranslation (where appropriate)
- sourceName
- sourceReference
- sourceUrl/reference metadata where licensed/allowed
- childExplanationAr
- childExplanationEn
- ageBand
- practicalAction
- verificationStatus
- reviewer
- contentVersion

Rules:
- Only VERIFIED content is shown.
- AI must not invent or paraphrase Quran text.
- Hadith must include source and verification/grade metadata.
- Scholar content must have attributable source.
- Child explanation must be reviewed before release.

---

# 9. Quran Data Integrity

The application must support all 114 surahs in its data architecture from the start.

Quran source data must be:
- versioned
- immutable at runtime except via controlled content update
- checksummed where practical
- covered by integrity tests

Tests must detect:
- missing surahs
- wrong ayah counts
- duplicate ayah keys
- broken ordering
- empty Quran text
- invalid references

Quran text and religious content must not depend on generative AI at runtime.

---

# 10. Audio & Memorization Engine

Required capabilities:
- per-ayah playback
- continuous passage playback
- previous/next ayah
- configurable repeat count
- custom repeat count
- repeat ayah range
- pause between repetitions
- playback speed controls only where they do not distort learning goals
- reciter selection
- Teacher Mode: reciter -> pause -> child repeats
- Continuous Mode
- Verse-by-Verse Mode
- Hide & Recall Mode
- Ayah Linking Mode
- Consolidation Mode
- Immersion Mode
- Tasmee' workflow

Initial reciter architecture must be extensible. Audio licensing/source verification is mandatory before distribution.

---

# 11. Smart Muraja'ah Engine

Must balance Ziyadah and Muraja'ah.

Inputs may include:
- memorization state
- last successful recall
- last review date
- recent mistakes
- consecutive successful recalls
- difficulty score
- passage linking performance

The scheduler must:
- bring weak ayat back sooner
- gradually increase intervals for stable ayat
- prioritize overdue weak material
- allow a review-only day when backlog is high
- explain decisions in parent-friendly language
- remain deterministic and unit-testable

Do not market the scheduler as medically/scientifically diagnostic.

---

# 12. Child Motivation

Use:
- garden growth
- stars/badges for meaningful milestones
- positive feedback
- family time rewards
- optional parent-created rewards
- gentle choices
- visible competence/progress

Avoid:
- shame
- fear
- punishment
- “you lost your streak”
- excessive material rewards
- endless points farming

Missed day message example:
“حديقتك اشتاقت لك 🌱 نبدأ اليوم بآية صغيرة؟”

---

# 13. Garden System

The garden visually evolves with verified progress.

Examples:
- ayah milestone -> sprout
- passage milestone -> flower
- page/meaningful milestone -> tree
- surah completion -> new garden feature
- juz milestone -> major garden area

Rules:
- Quran text/surah names are never placed under the avatar’s feet.
- Surah names appear on respectful raised cards/signs.
- Garden rewards must not modify memorization truth.
- Cosmetic state is derived from durable progress.

---

# 14. Child Screens / Product Map

The approved product map includes approximately 77 screen/states; implementation may combine them into Compose screens, sheets, dialogs, and flows.

Key groups:

## Onboarding
1. Splash
2. Language
3. Welcome
4. Parent intro
5. Parent PIN
6. Add child
7. Avatar/photo
8. Starting point
9. Daily plan
10. Memorization days
11. Weekly target
12. Reciter

## Garden
13. My Quran Garden
14. Next Station
15. Quick Jump
16. Weekly/Private Heroes

## Surah & Memorization
17. Surah Overview
18. Memorization Player
19. Repeat Settings
20. Range Repetition
21. Teacher Mode
22. Continuous/Verse Mode
23. Hide & Recall

## Understanding
24. Simple Meaning
25. New Words
26. What We Learned

## Review
27. Review Center
28. Smart Review Queue
29. Review by Listening
30. Complete the Verse
31. Next Verse
32. Arrange Verses
33. Audio Match
34. Hidden Verse Challenge
35. Review Result

## Achievements
36. Achievement Celebration
37. Stars
38. Badges
39. Gift Reveal
40. Garden Collection

## Bag
41. My Bag
42. Avatar Customization

## Progress
43. My Progress
44. Quran Map

## Parent Zone
45. Parent PIN Gate
46. Parent Dashboard
47. Children Profiles
48. Edit Child
49. Memorization Plan
50. Weekly Target
51. Rewards Manager
52. Parent Progress Report
53. Difficult Ayat
54. Activity History

## Challenges
55. Family Challenge
56. Private Challenge
57. Private Leaderboard

## Offline
58. Downloads
59. Download Manager
60. Offline Mode

## Settings
61. Child Settings
62. Parent Settings
63. Quran Display
64. Audio Settings
65. Notifications

## Account
66. Account
67. Convert Guest
68. Sync
69. Backup & Restore

## Privacy
70. Privacy Center
71. Delete Child
72. Delete Account

## About
73. About
74. Quran Sources
75. Help

## Daily Journey
76. Today’s Journey
77. End of Day Journey

Additional states introduced by QGMM:
- Why Quran card
- Morning Journey
- Evening Journey
- Immersion Mode
- Bedtime Mode
- Ayah Linking
- Consolidation
- Tasmee'

These may be implemented as nested flows rather than separate top-level destinations.

---

# 15. Navigation

Primary child navigation:
- Garden
- Learn
- Review
- Achievements
- My Bag

Parent Zone is gated.

Conceptual hierarchy:

Quran Garden
- Garden
  - Today’s Journey
  - Next Station
  - Quran Map
  - Quick Jump
- Learn
  - Surah
  - Memorize
  - Listen
  - Repeat
  - Teacher Mode
  - Meaning
- Review
  - Today’s Review
  - Smart Review
  - Quiz
  - Difficult Ayat
- Achievements
  - Stars
  - Badges
  - Garden Collection
  - Rewards
- My Bag
  - Quran Progress
  - Downloads
  - Avatar
  - Gifts
- Parent Zone
  - Children
  - Plans
  - Progress
  - Rewards
  - Challenges
  - Downloads
  - Account
  - Settings

---

# 16. Parent Zone

Must be protected by a parent PIN.

Capabilities:
- multiple child profiles
- independent child data isolation
- age band
- language
- reciter
- starting point
- memorization quantity
- memorization/review days
- habit anchors
- weekly goals
- rewards
- reports
- difficult ayat
- activity history
- downloads
- privacy controls
- account/sync

No child-to-child shaming comparisons.

---

# 17. Habit Anchors

Support “after X, Quran journey” rather than only clock alarms.

Examples:
- after Fajr
- after breakfast
- after returning home
- after Maghrib
- after brushing teeth
- custom parent-defined anchor

Clock reminders may optionally complement anchors.

---

# 18. Offline-First

Core app must function offline after required assets are available.

Offline:
- Quran text
- memorization state
- review schedule
- garden state
- progress
- local child profiles
- settings
- downloaded audio
- daily journeys
- verified bundled content

Network is optional for:
- account creation
- sync
- content/audio downloads
- backup
- private challenges

Local database is authoritative for active device state. Cloud sync must never silently erase newer local progress.

---

# 19. Downloads

Support:
- single surah
- selected passage where source permits
- full juz
- reciter packs

Features:
- progress
- pause/resume
- retry
- delete
- Wi-Fi-only option
- storage estimate
- integrity validation

---

# 20. Localization

Arabic:
- default
- full RTL
- Quran typography handled separately from UI typography

English:
- full LTR

No hardcoded user-facing strings in composables.

Religious translations/explanations are curated content, not generic machine translation.

---

# 21. Accessibility & Child UX

- large touch targets
- readable Quran text
- scalable UI
- screen reader labels
- no color-only status indicators
- reduced motion option
- gentle animation
- no flashing/strobe
- age-appropriate density
- landscape/tablet consideration where useful

---

# 22. Privacy & Child Safety

Default to data minimization.

- child can use pseudonym
- avatar preferred over real photo
- real photo optional and private
- no public child profile by default
- private challenge uses alias/avatar
- parent consent/gating for account/network/social functions
- clear delete-child flow
- clear delete-account flow
- explain local vs synced data

Compliance requirements must be reviewed before store release for target markets and Google Play Families policies.

---

# 23. Technical Requirements

Preferred baseline:
- Kotlin
- Jetpack Compose
- Material 3 + custom Quran Garden design system
- Clean Architecture / pragmatic modular architecture
- MVVM or unidirectional state flow
- Coroutines + Flow
- Room
- DataStore
- Hilt
- Navigation Compose
- Media3
- WorkManager
- offline-first repositories
- local single source of truth
- optional sync adapter

Use currently stable compatible library versions at implementation time. Do not pin stale versions simply because they appear in this document.

Target/compile SDK must satisfy current Google Play requirements at release time.

---

# 24. Data Domains

At minimum:
- Quran
- QuranContentVersion
- Reciter
- AudioAsset
- ChildProfile
- ParentSettings
- MemorizationPlan
- AyahProgress
- RecallAttempt
- ReviewSchedule
- ReviewResult
- DailyJourney
- HabitAnchor
- DailyPurposeCard
- GardenState
- Reward
- Badge
- Download
- ActivityEvent
- Challenge
- ChallengeParticipant
- SyncMetadata

Every child-owned record must include stable child/user scoping.

---

# 25. Reliability Requirements

- No destructive database migration in production.
- No sample data insertion that deletes real data.
- No startup code that clears transactions/progress/profiles.
- WorkManager initialization must have one authoritative configuration path.
- Database migrations must be tested.
- backup/restore must preserve relationships.
- sync must be idempotent.
- reward issuance must be idempotent.
- daily journey generation must be idempotent per child/day.
- Quran content update must be atomic.

---

# 26. Testing

Required:
- unit tests
- repository tests
- Room migration tests
- Quran integrity tests
- review scheduler tests
- memorization state transition tests
- child isolation tests
- daily journey idempotency tests
- reward idempotency tests
- download state tests
- offline tests
- localization/RTL tests
- navigation tests for critical flows
- parent PIN tests
- sync conflict tests if sync is enabled
- release build test

No phase is complete only because the UI renders.

---

# 27. Analytics

If analytics are used:
- privacy-minimized
- no Quran content typed by child
- no microphone recording content unless explicitly required and consented
- avoid advertising identifiers
- parent-visible policy
- child-safe configuration

Prefer product metrics such as:
- journey completion
- review backlog
- crash-free sessions
- download reliability

Do not use analytics to manipulate children into longer screen time.

---

# 28. Release Acceptance Criteria

A production candidate must:
1. Build cleanly in release.
2. Pass automated tests.
3. Preserve data across upgrade.
4. Work offline for core flow.
5. Complete Arabic and English critical flows.
6. Pass Quran dataset integrity gate.
7. Contain no unverified religious production content.
8. Protect Parent Zone.
9. Prevent child data leakage across profiles.
10. Restore audio/review state safely after process death where applicable.
11. Have no startup destructive seed/reset behavior.
12. Meet current Google Play target API and Families requirements.
13. Have privacy policy and deletion flows.
14. Have documented audio/text licensing/provenance.

---

# 29. Definition of Done

A feature is DONE only when:
- behavior is implemented
- persistence is correct
- offline behavior is defined
- Arabic/English strings exist
- accessibility is considered
- tests exist where logic is non-trivial
- no regression to existing approved flows
- documentation is updated
- build/tests pass
- Git diff is reviewed

---

# 30. Product North Star

The app should make a child feel:

“القرآن جزء جميل من يومي، أفهم لماذا أحفظه، أستطيع أن أتقدم خطوة صغيرة كل يوم، وما حفظته لا أتركه يضيع.”

The product optimizes for long-term love, accuracy, consistency, understanding, and retention — not maximum daily screen time or maximum daily memorization volume.
