# Garden milestone events — implementation map

The user authorized finishing the remaining application and asked to focus on construction, with comprehensive checks at phase end. No APK/AAB, paid service or religious content generation is involved.

Starting workspace Git HEAD is the stale local index `58ef36c3294d7324e97e9212d1e427bbb81fc208`; the verified publication baseline supplied by the root is main `5467cf2229aa8db8ae4123558d78e5b83ac89321`. Working status contains the concurrent family, reader, privacy and account source work; no reset, clean, staging or force push is performed by this addition.

## Existing behavior and confirmed gap

REQUIREMENTS sections12–14 and SPEC-KIT section14 describe meaningful garden milestones from ayah progress, surah/juz completion, review and consistency. MASTER section19 requires durable, idempotent progress-derived visuals.

`GardenAchievements` already issues five durable cosmetic unlock rules at1/3/5/10/25 stable ayahs. `GardenMap` separately computes surah and publisher-backed juz/page coverage. These correct rules, saved preferences, source boundaries and existing tests remain intact. The missing behavior is a bounded visible milestone collection for surah/juz completion and meaningful review/activity, outside those five cosmetic rules.

The existing `parent_reward_grants` ledger contains immutable owned events issued only in the same transaction as an actual credited review. It is already retained after later failure, included in backups/sync, and validated against owned recall evidence. `ParentRewardWallet` exposes this source, including alternate offline events for one child/ayah/credit ordinal. Spending a reward does not delete the evidence.

`garden_unlocks` and portable validation intentionally recognize only the five existing cosmetic rules. Adding unrelated badge identities there would change the established backup contract. A separate schema or another reward ledger is unnecessary: derive a deterministic read-only milestone collection from the already durable grant events, with stable child/kind/instance identities. No view action creates a grant, changes progress or awards extra stars.

## Implementation

- Add a bounded immutable projection: complete canonical surah coverage; complete juz coverage only with validated original publisher boundaries; review thresholds from distinct child/ayah/ordinal slots above the initial learning credit; and nonconsecutive verified activity-day thresholds.
- Activity days use UTC dates of retained grant events and require different credited slots. A bounded matching step prevents one slot copied across offline events from counting as several days, and keeps the count monotone when valid evidence is merged. No consecutive-day streak, expiry or missed-day loss is introduced.
- Reuse the existing reward inventory read and compute the projection off the main thread. Store it with the same child/security-epoch UI scope. Do not add queries, migrations, wire fields or sync kinds, and do not rewrite historical grants or unlocks.
- Show the collection on Garden, Bag and Achievements with source surah names on raised cards, translated accessible text, bounded initial rows and explicit expansion. No animation, audio or automatic celebration is introduced.
- Add domain regressions for exact canonical coverage, source-backed juz boundaries, duplicate-slot handling, activity matching, order independence, ownership and immutable collections. Run the appropriate integrated checks at phase end; do not claim a test or native/device acceptance before its actual result.

Expected source files are the new core projection/tests, a dedicated Compose panel/resources, the reward panel-state projection field, and narrow ViewModel/Screen call sites. Coordinate those shared files with their owners. Original contracts, Quran/audio/meaning payloads, previous Room exports, database/sync implementations and five earned cosmetic rules must not change.

## Construction status

The projection and three actual child-page call sites are implemented. Surah/juz badges use complete canonical coverage from retained grants; review thresholds are5/25/100 distinct due-review credit slots after first learning; activity thresholds are3/10/30 supported UTC dates and do not require consecutive days. The collection has at most150 entries and stable child/kind/instance identities. Its initial display is bounded to3 or6 rows, with the full collection in a lazy dialog.

The existing reward inventory read supplies the immutable events; `refreshRewards` computes the collection on `Dispatchers.Default`, then publishes it only for the same child/security epoch. No new database read, table, schema export, snapshot version/field or sync kind is added. The existing star count, cosmetic rules and saved customization are untouched. Older progress without retained credited-grant evidence does not manufacture a completion badge; the original earned cosmetic collection remains available.

Eight domain regressions were added for complete coverage, exact source juz boundaries, initial learning versus reviews, offline duplicate slots, nonconsecutive days and augmenting matching, union/order behavior, spending without evidence loss, ownership/source rejection, and immutable bounded identities. They have **not been run in this construction step**. Native compilation, regression, migration/lint and installed-device/visual acceptance are pending the phase-end gate, as requested by the user.
