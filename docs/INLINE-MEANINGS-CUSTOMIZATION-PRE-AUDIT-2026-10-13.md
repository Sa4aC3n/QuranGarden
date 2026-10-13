# Inline source display and earned customization — preparation audit

The owner authorized the remaining application work. Phase 5 source verification is running separately; its existing source files are frozen. This preparation adds new components only and does not claim that they are reachable or persisted in the application yet. No original contract, religious asset, provenance approval, existing source file, schema, signing material or packaging task is changed by this preparation.

## Observed source boundaries

`ContentFeatureController` loads the original Arabic Mokhtasar explanation and English Rowwad translation with `AndroidMeaningProvider`. The provider checks the pinned manifest, publisher/source/rights metadata, every chapter checksum and all 6,236 canonical keys. The existing dialog selects one source from the interface language. `ReadingPreferences` currently has four typography/display values and no independent inline-language toggles.

Original publisher content remains general and parent-guided, without a child adaptation approval. The project production ledger still requires its actual human reviews. A local source projection, a checksum result or this preparation cannot supply that approval.

`GardenMapOverview.inventory` projects the selected child's already saved cosmetic unlocks. Display counts, practice completion and a growth-stage number are not earning evidence. No existing child-private decoration selection is stored.

## Concrete new APIs

- `InlineMeaningPreferences(showArabicOriginal = false, showEnglishTranslation = false)` contains local display choices only.
- `InlineMeaningScope(childId, securityEpoch, ayah)` binds rendering and callbacks to the current owner and canonical position.
- `InlineMeaningPanelModel.prepare(scope, checkedQuran, arabicLoadResult, englishLoadResult)` creates two independent source entries from the existing provider results. It rejects crossed languages, changed original-source provenance and noncanonical keys. It preserves source text, nullable/empty footnotes and attribution exactly. A missing language never falls back to another language or generated text.
- `InlineMeaningAccess.canShow(state, scope, foreground)` requires the current selected surah in Learn or the exact ayah in a visible session stage. It revokes inline answers for other children/epochs, background, gates, settings, source absence, passage/exercise flows, guided/companion/modal overlays and hidden recall/verification steps. `InlineMeaningPanel` requires a current scope and explicit access result; unavailable or mismatched content supplies no original text to composition. Text uses its source's Arabic/English direction and normal scalable UI typography; the existing original Quran Text remains separate and untouched.
- `GardenCustomizationSelection(childId, selectedRuleId?)` stores a stable rule identity rather than an enum ordinal. `GardenCustomization.resolve/choose` accepts only recognized rule/decoration/threshold tuples from that child's current earned inventory. Unknown bounded restored choices remain visibly unavailable; they cannot become an automatic award or replacement selection.
- `GardenCustomizationRequest(childId, securityEpoch, decoration?)` validates the current child, foreground, epoch and fresh earned inventory before selection or clearing. `GardenCustomizationPanel` invokes the guarded request and reports no save itself.

## Activation sequence after the frozen batch is checked

1. Expose a scoped read projection from the already loaded controller cache, without another parser, HTTP request or source-text rewrite. Make the projection available below the original Quran Text inside each relevant VerseCard; retain the existing source dialog where useful.
2. Extend local reading preferences with the two booleans. Preserve defaults for legacy installs and atomically preserve the existing language/child/typography values. Recheck the current scope and access policy for inline toggle/retry callbacks.
3. Add child-private customization storage with an additive Room migration and matching versioned portable records. Reload durable child unlocks and repeat the guard inside the selection transaction. Source projections alone cannot establish earning. Preserve legacy snapshot bytes, child deletion, tombstones and restore/merge compatibility.
4. Connect the selected decoration to the garden presentation and place its chooser in the earned bag. Invalidated selections remain honest and grant no learning credit.
5. Compile and test the integrated Android source, migration and portable-data changes without packaging. Verify actual RTL/large-font/TalkBack/focus-mode rendering separately on a device. Only checked integrated source can close the corresponding product gaps.

## Preparation evidence and limits

The customization core passed isolated cached Kotlin compilation and 11 JUnit tests covering child ownership, exact rules, unknown/missing selections, immutable inventory, historical earned items and stale requests. Independent source review found no blocker in the standalone components. The inline source projection passed isolated cached Kotlin compilation against the existing catalog/model classes. XML/localization and resource-reference checks pass. Ten Android-side inline tests are added for actual checked source bytes, independent languages, attribution changes, canonical bounds, scope revocation, higher-priority overlays and hidden-answer blocking; they are not executed preparation evidence yet. Compose integration, Room persistence, snapshot compatibility and installed-device checks remain pending activation.

New files in this preparation:

```text
core/model/src/main/kotlin/com/qurangarden/core/settings/InlineMeaningPreferences.kt
core/model/src/main/kotlin/com/qurangarden/core/learning/GardenCustomization.kt
core/model/src/test/kotlin/com/qurangarden/core/learning/GardenCustomizationTest.kt
app/src/main/java/com/qurangarden/app/feature/InlineMeaningPanelModel.kt
app/src/main/java/com/qurangarden/app/feature/InlineMeaningAccess.kt
app/src/main/java/com/qurangarden/app/feature/InlineMeaningPanel.kt
app/src/main/java/com/qurangarden/app/feature/GardenCustomizationPanel.kt
app/src/test/java/com/qurangarden/app/feature/InlineMeaningPanelModelTest.kt
app/src/main/res/values/inline_meaning_strings.xml
app/src/main/res/values-ar/inline_meaning_strings.xml
app/src/main/res/values-en/inline_meaning_strings.xml
app/src/main/res/values/customization_strings.xml
app/src/main/res/values-ar/customization_strings.xml
app/src/main/res/values-en/customization_strings.xml
docs/INLINE-MEANINGS-CUSTOMIZATION-PRE-AUDIT-2026-10-13.md
```
