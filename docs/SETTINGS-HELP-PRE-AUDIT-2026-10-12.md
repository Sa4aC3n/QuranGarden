# Settings, help and local privacy notice pre-implementation audit — 12 October 2026

The owner authorized completing the remaining application. This bounded audit precedes
the settings/help implementation and uses the immutable original contracts. Publication
and integration are owned by the root agent; no package generation is authorized here.

## Existing source and contract obligations

- `REQUIREMENTS.md` sections 4, 11, 20–22 and `SPEC-KIT.md` sections 27/29 require
  age-appropriate interaction, settings, About, Help, privacy controls, resource-based
  Arabic/English text and honest explanations of local versus optional synced data.
- `ReadingSettingsScreen.kt` already exposes independent Quran font size, high contrast,
  reduced motion and focus controls. `ReadingPreferences.kt` validates the stored values.
- The existing feature controller and parent screen own guarded account, profile, reminder,
  download, backup and manual sync actions. A settings hub must route to those controls;
  it must not duplicate authorization or create automatic network operations.
- `docs/BACKUP-SYNC.md`, the privacy draft and its inspected source describe ordinary
  Room storage, separately encrypted PIN/token vaults, manual encrypted snapshots,
  independent device notification consent, provider audio requests and different
  child/account/export deletion scopes. The public privacy policy is still a source draft,
  with hosting/effective date/provider retention/release review pending.
- `LearningExercisePolicy` already adjusts exercise choices/complexity for four age bands.
  Time suggestions may guide a parent but must never change Quran text, award learning
  credit, start a timer or impose a medical/developmental claim.

## Owned implementation boundary

Add new standalone settings/About/Help/PrivacyCenter composables and three matching
resource files. Preserve the existing reading panel and route parent actions through the
existing fresh-PIN gate. Source links/support contact open only after a user's click;
no message is sent by a tool. Add a pure age-band suggestion policy and meaningful
boundary checks if the activation owner integrates the suggestion. No religious content,
assets, original contracts, storage schema, credentials, backend, publication refs or
`AppScreen`/`AppState`/`AppViewModel` are modified by this work owner.

## Verification and limits

Check resource-key parity, UTF-8/XML validity, reference coverage and source diffs. The
root performs native source-only compilation/tests/lint, routing integration and checked
publication. Human privacy approval, public hosting and actual TalkBack/device navigation
remain separate acceptance work. The new notice must explicitly preserve those limits.
